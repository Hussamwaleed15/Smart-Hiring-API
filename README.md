# Smart Hiring API

Technical documentation baseline for the Smart Hiring API. Only the backend foundation (M1-T01) exists.

## Technical documentation

- [Exact API contract](docs/API_CONTRACT.md) — authoritative and preserved byte-for-byte.
- [Architecture baseline](docs/ARCHITECTURE.md) — approved technical direction and unresolved verification needs.
- [Technical decisions](docs/DECISIONS.md).
- [Testing policy](docs/TESTING_POLICY.md).
- [Academic AI usage disclosure](docs/AI_USAGE_DISCLOSURE.md).

## Current state

The repository has a backend skeleton and no business routes. See docs/CONFIGURATION.md. The official
`simulator.py`, `watch.py`, and `mock_server.py` files are not available, so exact compatibility remains unverified.

The backend uses Java 21, Spring Boot 3.5.16, and the checked-in Gradle 8.14.3 Wrapper. On Windows run
`gradlew.bat clean build`; on macOS or Linux run `./gradlew clean build`. Import the repository root in IntelliJ IDEA
as a Gradle project and select a Java 21 Gradle JVM.

The team must make genuine contributions from each member's own account and comply with the applicable academic policy.
