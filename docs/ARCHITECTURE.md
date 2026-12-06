# Architecture V3.0 Baseline

## Baseline

A Java 21 and Spring Boot 3 backend codebase runs in distinct API and worker roles rather than a complex microservice estate. PostgreSQL is the durable system of record; Redis supports ranking, counters, replay metadata and live publication; Kafka decouples accepted applications from scoring workers. React, TypeScript and Vite provide the GUI. Docker Compose runs the local system.

## Approved components

- PostgreSQL with Flyway migrations.
- Redis Sorted Sets, hashes, Lua, Pub/Sub, AOF and a persistent volume.
- Kafka for asynchronous work.
- Apache Tika for PDF, DOCX and TXT extraction.
- TF-IDF and cosine similarity as required by the scoring contract.
- SSE for live updates and replay behavior.
- Spring Data Redis/Lettuce as the proposed Java client path.
- Testcontainers or Compose-based integration testing; final choice pending evidence.

## Explicit exclusions

No MongoDB, Redis Streams, API Gateway, JWT/LDAP, or full microservices unless a later approved requirement proves a need. Transactional Outbox is conditional on failure testing, not an approved default.

## Data and event flow

1. API validates and durably accepts an application.
2. Accepted work is published to Kafka without violating the contract's immediate visibility rules.
3. Idempotent workers parse and score against the current scoring version.
4. PostgreSQL stores durable results; Redis is updated atomically for ranking and counters.
5. Change feed and SSE expose ordered live updates with reconnection behavior.

## Unverified points

Exact tie-breaking representation, acceptance recovery, stale-version protection, close/delete races, Redis rebuild, force-rescore semantics, SSE replay, and performance targets require tests. These items remain unresolved and require the verification tests listed in the public testing policy; detailed ownership is tracked outside the repository.
