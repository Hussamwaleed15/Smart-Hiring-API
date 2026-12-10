# Decision Log

| Decision | Status | Rationale |
| --- | --- | --- |
| Java 21 and Spring Boot 3 | Approved baseline | Supported by Java/Redis lab material and team plan |
| Gradle Kotlin DSL and Gradle Wrapper 8.14.3 | Approved baseline | Project-owner decision; supports Java 21 and Spring Boot 3.5.16 while keeping application source in Java |
| One backend codebase with API/worker roles | Approved baseline | Avoid unnecessary microservice complexity |
| PostgreSQL plus Redis plus Kafka | Approved baseline | Durable record, fast ranking, async processing |
| React, TypeScript and Vite | Approved baseline | Required usable GUI and live integration |
| SSE instead of WebSocket | Approved baseline | Contract exposes SSE route |
| Flyway, Tika and TF-IDF | Approved baseline | Schema control and contract-required processing |
| Redis Streams, MongoDB, API Gateway, JWT/LDAP | Excluded from baseline | No demonstrated requirement |
| Transactional Outbox | Pending test evidence | Candidate recovery solution, not yet proven necessary |
| Testcontainers vs Compose tests | Pending | Select after environment and CI constraints are known |
| Branch naming convention | Pending | Instructor specifies PR title, not branch format |
| Current delivery date | Pending | Historical plan cited 20 December without verified year/current validity |
