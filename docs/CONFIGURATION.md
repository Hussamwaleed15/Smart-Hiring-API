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

Known limits: the `local` profile fixes the role, and the `test` profile fixes the role and API port,
so APP_ROLE / APP_PORT do not override those values. No web server or routes exist yet.
