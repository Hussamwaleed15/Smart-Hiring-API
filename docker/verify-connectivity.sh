#!/usr/bin/env bash
# Service-connectivity evidence for M1-T02. Run from the repository root.
set -euo pipefail
export MSYS_NO_PATHCONV=1   # stop Git Bash on Windows rewriting container paths

pass() { echo "PASS: $1"; }
fail() { echo "FAIL: $1"; exit 1; }
dc() { docker compose "$@"; }
psql_run() { dc exec -T postgres sh -c "PGPASSWORD=\"\$POSTGRES_PASSWORD\" psql -h postgres -U \"\$POSTGRES_USER\" -d \"\$POSTGRES_DB\" -v ON_ERROR_STOP=1 -Atc \"$1\""; }

echo "commit=$(git rev-parse HEAD)"
dc version
# Each check is on its own line so that "set -e" stops the script on failure.
dc config --quiet
pass "compose file is valid"
dc up -d --wait postgres redis kafka
pass "all three services are healthy"

for name in redis kafka; do dc exec -T postgres getent hosts "$name"; done
pass "service names resolve on the network"
[[ $(psql_run "SELECT 1" | tr -d '\r') == 1 ]] || fail "PostgreSQL query"
pass "PostgreSQL query by service name, with password"
[[ $(dc exec -T redis redis-cli -h redis ping | tr -d '\r') == PONG ]] || fail "Redis ping"
pass "Redis by service name"
dc exec -T kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:19092 --list
pass "Kafka by service name"

# Negative case: a stopped dependency must be detected.
dc stop redis
if dc exec -T postgres getent hosts redis; then fail "stopped Redis still resolves"; else pass "stopped Redis is unavailable"; fi
dc up -d --wait redis
pass "Redis recovered"

# Persistence: PostgreSQL data must survive removing the containers.
psql_run "CREATE TABLE IF NOT EXISTS connectivity_sentinel(id int)"
psql_run "INSERT INTO connectivity_sentinel VALUES (1)"
dc down
dc up -d --wait postgres redis kafka
[[ $(psql_run "SELECT count(*) > 0 FROM connectivity_sentinel" | tr -d '\r') == t ]] || fail "data lost"
pass "PostgreSQL data survived down/up"
psql_run "DROP TABLE connectivity_sentinel"

dc ps
echo "ALL CHECKS PASSED"
