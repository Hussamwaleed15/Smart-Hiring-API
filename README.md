# Smart Hiring API

High-throughput, event-driven candidate screening, real-time CV scoring, and live recruiter leaderboard platform built with **Java 21**, **Spring Boot 3.5**, **Apache Kafka 3.9**, **Redis 7.4**, **PostgreSQL 17**, and **React 18 + TypeScript**.

## Overview

**Smart Hiring API** ingests thousands of job applications per second via single JSON submissions, CV file uploads (`PDF`, `DOCX`, `TXT`), and high-throughput batch endpoints (`up to 1,000 applications / 20 MB per request`). Applications are deduplicated atomically in Redis, published to Apache Kafka, scored asynchronously by horizontally scalable workers using deterministic weighted scoring and knockout rules, ranked live in Redis Sorted Sets, persisted in batches to PostgreSQL, and streamed in real time to a React recruiter dashboard over **Server-Sent Events (SSE)**.

### Key Capabilities

* **High-Throughput Event Pipeline:** Decoupled REST ingestion and Kafka `applications` / `rescore` topics with `application_id` partitioning (`acks=1`, `linger.ms=5`, `lz4` compression).

* **Atomic Deduplication & Idempotency:** Race-free one-application-per-email-per-job enforcement via Redis `HSETNX` (`job:{id}:emails`), idempotent replay detection (`202` with `"duplicate": true`), and immediate `QUEUED` stub visibility.

* **Deterministic Multi-Factor Scoring:** Weighted matching across normalized skills (with canonical alias table), experience ratio, education hierarchy, and TF-IDF cosine text similarity, plus `must_have` knockout enforcement.

* **Versioned Live Rescoring:** Updating job scoring requirements automatically bumps `version`, triggers asynchronous rescoring via Kafka `rescore`, and protects scores monotonically so stale workers never overwrite newer versions.

* **Sub-Millisecond Leaderboard & Live SSE:** Hot-path ranking served directly from Redis Sorted Sets (`ZREVRANGE`) with exact deterministic tie-breaking, blind-review redaction, and real-time `TOP_CHANGED` / `DECISION_CHANGED` / `JOB_UPDATED` / `JOB_CLOSED` streaming.

* **Security & Observability:** Optional `X-API-Key` authentication (`AUTH=1`), Redis-backed per-IP sliding-window rate limiting (`20 req/s` on single/upload routes, batch exempt), live `/api/v1/health` dependency probes, and rolling throughput metrics at `/api/v1/stats`.

* **Full Recruiter & Candidate Web Dashboard:** React 18 + TypeScript + Vite interface for job management, drag-and-drop CV submission, live SSE leaderboard filtering, candidate detail drawers, and job analytics histograms.

## System Architecture

```mermaid
flowchart LR
    UI["React Dashboard / API Clients"] -->|REST & SSE| API["Spring Boot API (Java 21)"]
    API -->|Atomic HSETNX & QUEUED Stub| REDIS["Redis 7.4 (AOF)"]
    API -->|Publish application_id key| KAFKA["Apache Kafka 3.9 (KRaft)"]
    KAFKA -->|Consume scoring-workers| WORKERS["Scoring & Rescore Workers"]
    WORKERS -->|Atomic Lua ZSET + Pub/Sub| REDIS
    WORKERS -->|Batch Versioned Upsert| PG["PostgreSQL 17.7 (Flyway)"]
    API -->|Job CRUD & Search| PG
    REDIS -->|SSE Fan-out job:id:pub| API

```

## Technology Stack

| Layer | Technology | 
| ----- | ----- | 
| **Backend Runtime** | Java 21, Spring Boot 3.5.16, Spring Web, Spring JDBC, Spring Data Redis (Lettuce + Commons Pool 2) | 
| **Build System** | Gradle 8.14.3 (Kotlin DSL Wrapper) | 
| **Message Broker** | Apache Kafka 3.9.1 (KRaft mode, `applications` & `rescore` topics, `schema-version=1`) | 
| **In-Memory Store** | Redis 7.4 Alpine (AOF persistence, Sorted Sets, Hashes, Pub/Sub) | 
| **Durable Database** | PostgreSQL 17.7 + Flyway schema migrations (`V1`–`V3`) | 
| **Frontend Dashboard** | React 18, TypeScript, Vite 5, Vitest | 
| **Testing & CI** | JUnit 5, Spring MockMvc, Testcontainers (PostgreSQL, Redis, Kafka), GitHub Actions | 
| **Containerization** | Docker & Docker Compose (`compose.yaml`) | 

## Scoring Formula

Every non-knocked-out application receives a deterministic score from **0 to 100** (rounded to 2 decimals):

$$
\text{score} = 100 \times \left( w_{\text{skills}} \cdot S_{\text{skills}} + w_{\text{exp}} \cdot S_{\text{exp}} + w_{\text{edu}} \cdot S_{\text{edu}} + w_{\text{text}} \cdot S_{\text{text}} \right)
$$

* **Skills (**$S_{\text{skills}}$**):** `0.85 * weighted_required_match + 0.15 * nice_to_have_match` after lowercasing, trimming, and canonical alias normalization (`js -> javascript`, `ts -> typescript`, `k8s -> kubernetes`, `postgres -> postgresql`, `node/node.js -> nodejs`, `golang -> go`, `c# -> csharp`).

* **Experience (**$S_{\text{exp}}$**):** `min(1, years_experience / min_years_experience)` (or `1.0` when `min_years_experience == 0`).

* **Education (**$S_{\text{edu}}$**):** `min(1, candidate_level / min_education_level)` across `NONE (0)`, `HIGH_SCHOOL (1)`, `BACHELOR (2)`, `MASTER (3)`, `PHD (4)`.

* **Text Similarity (**$S_{\text{text}}$**):** TF-IDF cosine similarity between job description and candidate `cv_text`.

* **Knockout Rule:** Missing any `must_have: true` skill sets `knocked_out: true` and excludes the candidate from ranked positions (`rank: null`).

## API Surface (19 Routes + Live Dashboard)

Full request/response schemas and error codes are specified in [docs/API_CONTRACT.md](docs/API_CONTRACT.md).

| \# | Method | Path | Purpose | Status | 
| ----- | ----- | ----- | ----- | ----- | 
| 1 | `POST` | `/api/v1/jobs` | Create a job posting | `201` | 
| 2 | `GET` | `/api/v1/jobs` | List jobs with status filter & pagination | `200` | 
| 3 | `GET` | `/api/v1/jobs/{job_id}` | Retrieve job details & live counters | `200` | 
| 4 | `PATCH` | `/api/v1/jobs/{job_id}` | Update job metadata or scoring criteria (auto-rescore) | `200` | 
| 5 | `POST` | `/api/v1/jobs/{job_id}/close` | Close job & apply 7-day Redis TTL | `200` | 
| 6 | `POST` | `/api/v1/jobs/{job_id}/applications` | Apply via JSON payload -> Kafka | `202` | 
| 7 | `POST` | `/api/v1/jobs/{job_id}/applications/upload` | Apply via CV file (`PDF`, `DOCX`, `TXT`, max 5 MB) | `202` | 
| 8 | `POST` | `/api/v1/jobs/{job_id}/applications/batch` | High-throughput batch apply (up to 1,000 / 20 MB) | `202` | 
| 9 | `GET` | `/api/v1/applications/{application_id}` | Retrieve single application, live rank & breakdown | `200` | 
| 10 | `GET` | `/api/v1/jobs/{job_id}/applications` | Search & filter applications (paginated) | `200` | 
| 11 | `PATCH` | `/api/v1/applications/{application_id}/decision` | Set recruiter decision (`NEW`, `SHORTLISTED`, `REJECTED`, `HIRED`) | `200` | 
| 12 | `GET` | `/api/v1/jobs/{job_id}/leaderboard` | Hot-path ranked leaderboard from Redis | `200` | 
| 13 | `GET` | `/api/v1/jobs/{job_id}/changes` | Cursor-based change feed (`after_seq`) | `200` | 
| 14 | `GET` | `/api/v1/jobs/{job_id}/stream` | Real-time Server-Sent Events (SSE) stream | `200` | 
| 15 | `GET` | `/api/v1/jobs/{job_id}/stats` | Funnel metrics, score histogram & skill coverage | `200` | 
| 16 | `POST` | `/api/v1/jobs/{job_id}/rescore` | Force full asynchronous rescore | `202` | 
| 17 | `DELETE` | `/api/v1/jobs/{job_id}` | Cascade-delete job, applications & Redis keys | `200` | 
| 18 | `GET` | `/api/v1/health` | Dependency liveness & readiness probe | `200` | 
| 19 | `GET` | `/api/v1/stats` | Global ingestion throughput & queue lag counters | `200` | 
| UI | `GET` | `/dashboard/{job_id}` | Live recruiter & candidate web dashboard | `200` | 

## Bonus Features (`/api/v1/bonus/**`)

* **Persistent Webhooks:** `POST` / `GET` / `DELETE /api/v1/bonus/jobs/{job_id}/webhooks`
* **Interview Scheduling:** `POST` / `GET` / `PATCH /api/v1/bonus/applications/{application_id}/interviews` and `/api/v1/bonus/interviews/{interview_id}`
* **Candidate Self-Service Tracking:** `POST /api/v1/bonus/applications/{application_id}/status-token`, `GET /api/v1/bonus/candidate-status/{token}`
* **Extended Web UI:** Bilingual English/Arabic (`RTL`), Light/Dark theme, Live System Monitoring (`/monitoring`), Side-by-Side Candidate Comparison (`/compare/{job_id}`), Printable Reports (`/report/{job_id}`), Candidate Tracking Portal (`/track/{token}`), and CSV/PDF Exports.

## Quick Start

### Prerequisites

* **Docker & Docker Compose** (required to run the full stack: PostgreSQL, Redis, Kafka, API, Workers, and Web UI)
* **Python 3** (optional, for running the E2E verification, demo seed, and load-test scripts)
* **Java 21 & Node.js 20+** (optional, only needed for local builds/tests outside Docker)

### 1. Clone the Repository

```bash
git clone [https://github.com/Hussamwaleed15/Smart-Hiring-API.git](https://github.com/Hussamwaleed15/Smart-Hiring-API.git)
cd Smart-Hiring-API
```

### 2. Start the Full Stack (Single Command)

Default environment values work out of the box—no `.env` file is required to run locally.

```bash
docker compose up --build -d
```

Wait ~20-30 seconds for PostgreSQL, Redis, Kafka, and the Spring Boot app to initialize, then verify health:

```bash
curl http://localhost:8000/api/v1/health
```

### 3. Open the Web Dashboard

| Page | URL |
| ----- | ----- |
| **Jobs Overview & Recruiter Home** | `http://localhost:8000` |
| **Live Job Leaderboard (SSE)** | `http://localhost:8000/dashboard/{job_id}` |
| **Candidate Comparison** | `http://localhost:8000/compare/{job_id}` |
| **Printable Hiring Report** | `http://localhost:8000/report/{job_id}` |
| **System Monitoring** | `http://localhost:8000/monitoring` |
| **Candidate Status Tracker** | `http://localhost:8000/track/{token}` |

### 4. Seed Demo Data & Run Verification Scripts

Populate sample jobs and candidates for a quick walkthrough:

```bash
python3 scripts/seed_demo.py [http://127.0.0.1:8000](http://127.0.0.1:8000)
```

Run the full End-to-End verification suite (API contract, scoring, SSE, rescore, and bonus routes):

```bash
python3 scripts/e2e_full.py [http://127.0.0.1:8000](http://127.0.0.1:8000)
```

Run the throughput load test:

```bash
python3 scripts/load_test.py [http://127.0.0.1:8000](http://127.0.0.1:8000)
```

### 5. Stop & Reset Services

```bash
docker compose down -v
```

### Optional Configuration & Local Frontend Dev Mode

To customize credentials or enable API key authentication / rate limiting, copy `.env.example` to `.env`:

```bash
cp .env.example .env
```

Key toggles in `.env`:
* `AUTH=true` and `API_KEY=<secret>` to require `X-API-Key` on protected endpoints.
* `RATE_LIMIT_ENABLED=true` and `RATE_LIMIT_RPS=20` to control per-IP rate limits.

To run the React frontend with hot reload during development:

```bash
cd frontend
npm install
npm run dev
```

## Testing & Verification

### Backend Unit & Contract Tests (Offline, No Docker Required)

```
./gradlew test

```

On Windows:

```
gradlew.bat test

```

### Backend Integration Tests (Testcontainers: PostgreSQL, Redis, Kafka)

```
./gradlew integrationTest

```

### Full Verification Build

```
./gradlew clean build

```

### Frontend Unit Tests & Production Build

```
cd frontend
npm test
npm run build

```

## Project Structure

```
Smart-Hiring-API/
├── compose.yaml                          Docker Compose stack (Postgres, Redis, Kafka, API, Workers)
├── build.gradle.kts                      Gradle 8.14.3 Kotlin DSL build & test tasks
├── docs/                                 Authoritative specs (API_CONTRACT, ARCHITECTURE, KAFKA, REDIS)
├── frontend/                             React 18 + TypeScript + Vite recruiter & candidate dashboard
│   └── src/
│       ├── api/                          Typed API client, DTOs & mock fixtures
│       ├── components/                   AppShell, JobFormModal, CandidateDetailsDrawer, JobAnalyticsPanel
│       ├── hooks/                        useJobStream (SSE with after_seq reconnect)
│       └── pages/                        JobsOverviewPage, ApplyPage, DashboardPage
└── src/
    ├── main/java/com/smarthiring/
    │   ├── applications/                 Validation, dedup, CV extraction/parsing, single/upload/batch APIs
    │   ├── config/                       Typed SmartHiringProperties configuration
    │   ├── jobs/                         Job CRUD, versioning, close/delete & rescore triggers
    │   ├── messaging/                    Kafka topics, producer/consumer config & message codec
    │   ├── persistence/                  Version-monotonic batch PostgreSQL writer
    │   ├── ranking/                      Redis sorted-set leaderboard, tie-breaking & rebuild service
    │   ├── redis/                        Redis key schema, connection pooling & recovery hooks
    │   ├── scoring/                      Skill normalization, weighted matching & scoring engine
    │   ├── security/                     API key authentication & Redis sliding-window rate limiter
    │   └── system/                       Health probes & rolling system metrics (/health, /stats)
    ├── main/resources/db/migration/      Flyway PostgreSQL migrations (V1–V3)
    └── test/                             Unit, MockMvc contract & Testcontainers integration suites

```

## Documentation Index

* [docs/API_CONTRACT.md](docs/API_CONTRACT.md) — Authoritative contract for all 19 routes, scoring math, and Redis/DB schemas.

* [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — System design and module boundaries.

* [docs/DATABASE_SCHEMA.md](docs/DATABASE_SCHEMA.md) — PostgreSQL tables, constraints, and Flyway migrations.

* [docs/KAFKA.md](docs/KAFKA.md) — Topic partitioning, producer/consumer settings, and message schemas.

* [docs/REDIS.md](docs/REDIS.md) — Key schema, AOF persistence, connection pooling, and rebuild hooks.

* [docs/APPLICATION_VALIDATION_MATRIX.md](docs/APPLICATION_VALIDATION_MATRIX.md) — Exact validation rules and HTTP error mappings.

* [docs/M3_TO_M4_APPLICATION_INTERFACE.md](docs/M3_TO_M4_APPLICATION_INTERFACE.md) — Ingestion-to-scoring handoff contract.

* [docs/CONFIGURATION.md](docs/CONFIGURATION.md) — Environment variables and Spring Boot property precedence.

* [docs/TESTING_POLICY.md](docs/TESTING_POLICY.md) — Unit, contract, and Testcontainers integration testing standards.

## Team

| Role | Member | GitHub | Ownership | 
| ----- | ----- | ----- | ----- | 
| **M1** | Mahmoud El Sayed Abdel Galil | [@Mahmoudelsa7ed](https://github.com/Mahmoudelsa7ed) | Platform Foundation, Docker Compose, Kafka, Redis, Auth & Rate Limiting, Health & Stats | 
| **M2** | Hussam Waleed Sabry Abdelhalim | [@Hussamwaleed15](https://github.com/Hussamwaleed15) | PostgreSQL & Flyway Migrations, Job Lifecycle CRUD, Versioned Batch Persistence | 
| **M3** | Ahmed Mohamed Mohamed Taha El Sayed | [@ahmedtaha808](https://github.com/ahmedtaha808) | Application Contracts, Atomic Redis Deduplication, Single/Upload/Batch Ingestion, CV Parsing | 
| **M4** | Mohamed Hany Ali Ismail El Ghannam | [@Mohammedhany74](https://github.com/Mohammedhany74) | Skill Normalization, Weighted Scoring & TF-IDF Engine, Kafka Workers, Rescore Coordinator | 
| **M5** | Mohamed Mosaad Ibrahim Mostafa | [@MoSaad887](https://github.com/MoSaad887) | Redis Leaderboard & Tie-Breaking, Atomic Lua Updates, Search, Decisions, SSE Stream, Analytics | 
| **M6** | Mohamed Osama | [@mohamed-osama12680](https://github.com/mohamed-osama12680) | React 18 + TypeScript Recruiter & Candidate Dashboard, Live SSE UI, Analytics & E2E Integration | 
