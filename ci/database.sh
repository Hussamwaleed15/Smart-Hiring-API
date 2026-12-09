#!/usr/bin/env bash
set -euo pipefail
evidence=$1
suffix=$(python3 -c 'import uuid; print(uuid.uuid4().hex[:12])')
network=ci-db-$suffix
db=ci-postgres-$suffix
pg_image=postgres:17.7-alpine
flyway_image=flyway/flyway:11.20.3-alpine
docker network create --internal "$network" >/dev/null
trap 'docker rm -f "$db" >/dev/null 2>&1 || true; docker network rm "$network" >/dev/null' EXIT
# The disposable DB is reachable only over its dedicated network. No ports are published.
docker run -d --name "$db" --network "$network" -e POSTGRES_HOST_AUTH_METHOD=trust "$pg_image" >/dev/null
for attempt in {1..30}; do
  if docker exec "$db" pg_isready -h 127.0.0.1 -U postgres; then break; fi
  sleep 1
done
docker exec "$db" pg_isready -h 127.0.0.1 -U postgres
docker image inspect --format '{{json .RepoDigests}}' "$pg_image"
docker pull "$flyway_image"
docker image inspect --format '{{json .RepoDigests}}' "$flyway_image"
sql() { docker exec -i "$db" psql -X -U postgres -v ON_ERROR_STOP=1 "$@"; }
flyway() {
  local database=$1
  shift
  docker run --rm --network "$network" -v "$PWD/src/main/resources/db/migration:/flyway/sql:ro" \
    "$flyway_image" "-url=jdbc:postgresql://$db:5432/$database" -user=postgres -validateMigrationNaming=true "$@"
}
sql -c 'CREATE DATABASE fresh'
sql -c 'CREATE DATABASE upgrade'
flyway fresh migrate
flyway fresh validate
sql -d fresh -c "SELECT version, success FROM flyway_schema_history WHERE version IN ('1','2') ORDER BY installed_rank"
[[ $(sql -d fresh -Atc "SELECT count(*) FROM flyway_schema_history WHERE success AND version IN ('1','2')") == 2 ]]
sql -d fresh < src/test/resources/db/constraints.sql 2>&1 | tee "$evidence/constraints.txt"
grep -Fq 'incomplete SCORED row rejected by ck_applications_score_state' "$evidence/constraints.txt"
grep -Fq 'constraint and foreign-key checks passed' "$evidence/constraints.txt"
sql -d fresh < src/test/resources/db/query-plan.sql | tee "$evidence/query-plan.txt"
# The second plan must establish index usability. The normal planner result is retained separately.
sed -n '/forced diagnostic/,$p' "$evidence/query-plan.txt" | grep -E 'Index (Only )?Scan using idx_applications_rank'
[[ $(tail -n 12 "$evidence/query-plan.txt" | grep -c '^ on[[:space:]]*$') == 1 ]]
flyway upgrade -target=1 migrate
sql -d upgrade -c "INSERT INTO jobs(job_id,title,description,requirements,weights) VALUES (7001,'CI sentinel','upgrade check','{}','{}')"
flyway upgrade migrate
flyway upgrade validate
[[ $(sql -d upgrade -Atc "SELECT count(*) FROM jobs WHERE job_id=7001") == 1 ]]
[[ $(sql -d upgrade -Atc "SELECT count(*) FROM pg_indexes WHERE schemaname='public' AND indexname='idx_applications_rank'") == 1 ]]
echo 'Database cases passed: fresh migrate, validate, constraints, query-plan, setting restoration, V1 upgrade sentinel and rank index.'
