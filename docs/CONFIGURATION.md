# Configuration

Build and test: `./gradlew clean build` (Java 21). On Windows use `gradlew.bat clean build`.

The Gradle Wrapper is the supported build entry point; no system Gradle installation is required. IntelliJ IDEA
should import the repository root as a Gradle project and use the Wrapper with a Java 21 Gradle JVM.

| Variable | Default |
|---|---|
| APP_ROLE | api |
| APP_PORT | 8000 |
| POSTGRES_HOST / POSTGRES_PORT | localhost / 5432 |
| POSTGRES_DB / POSTGRES_USER | smart_hiring / smart_hiring |
| POSTGRES_PASSWORD | empty |
| KAFKA_BOOTSTRAP_SERVERS / KAFKA_PORT | localhost:9092 / 9092 |
| REDIS_HOST / REDIS_PORT | localhost / 6379 |
| AUTH / API_KEY | false / empty |

The Java application serves `POST /api/v1/jobs` on `APP_PORT`. Spring JDBC uses the
`POSTGRES_*` settings above. The `local` and `test` profiles select the application role
without changing the data source. The test profile's `smart-hiring.ports.api` value is
configuration metadata. The embedded server binds to `server.port`.

### Apply the database schema before starting the API

Use the existing Flyway 11.20.3 deployment step against the intended PostgreSQL database.
Set `FLYWAY_USER` and `FLYWAY_PASSWORD` in the Flyway environment using the deployment's
database credentials. From the repository root, run the following with a Flyway CLI that
can reach PostgreSQL:

```sh
flyway -url="jdbc:postgresql://${POSTGRES_HOST:-localhost}:${POSTGRES_PORT:-5432}/${POSTGRES_DB:-smart_hiring}" \
  -locations="filesystem:src/main/resources/db/migration" -validateMigrationNaming=true migrate
flyway -url="jdbc:postgresql://${POSTGRES_HOST:-localhost}:${POSTGRES_PORT:-5432}/${POSTGRES_DB:-smart_hiring}" \
  -locations="filesystem:src/main/resources/db/migration" -validateMigrationNaming=true validate
./gradlew bootRun
```

Application startup leaves schema management to Flyway. Use the configured PostgreSQL
instance and the existing V1 and V2 migrations. Dependency-free configuration tests
continue to run without provisioning a database.

### Create Job scoring weights

Central engineering interpretation for Issue #8: each scoring weight is in the inclusive
range `[0, 1]`, and the exact decimal sum must differ from `1.0` by at most `0.001`.
Invalid weights return `422 INVALID_WEIGHTS`. Accepted numeric values are persisted
without normalization. Downstream M4 scoring must clamp the raw final score to
`[0, 100]` before rounding to two decimal places. This resolves the score-range and
weight-tolerance requirements pending compatibility verification with the official
executable reference. Issue #8 prepares the stored inputs for that downstream work.
