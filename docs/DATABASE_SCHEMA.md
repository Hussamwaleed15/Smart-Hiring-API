# PostgreSQL schema and migration notes

This schema is the isolated M2-T01 persistence foundation for contract routes 1–17. It does not configure the backend, Redis, Kafka, or HTTP controllers.

## Entity diagram

```mermaid
erDiagram
    JOBS ||--o{ APPLICATIONS : receives
    JOBS ||--o{ JOB_CHANGES : records

    JOBS {
        bigint job_id PK
        jsonb requirements
        jsonb weights
        int version
        bigint change_seq
        varchar status
        timestamptz closes_at
    }
    APPLICATIONS {
        varchar application_id PK
        bigint job_id FK
        varchar email
        varchar processing_status
        numeric score
        int job_version
        int scored_version
        timestamptz applied_at
    }
    JOB_CHANGES {
        bigint job_id PK,FK
        bigint seq PK
        varchar type
        jsonb payload
        timestamptz ts
    }
```

## Contract decisions

- `application_id` is the idempotency key. `(job_id, lower(email))` is unique as the database's final defence for the one-application-per-email rule.
- Job and scored versions are positive. A scored row must have its score, scored version, and scoring timestamp together; queued and failed rows cannot retain partial score state.
- Scores are constrained to 0–100, experience to 0–60, `top_n` to 1–100, and state fields to the contract enums.
- Deleting a job cascades to its durable applications and retained change events, matching route 17 cleanup.
- `job_changes` stores the durable low-volume events named by the contract. `APPLICATION_SCORED` remains excluded because the contract explicitly says not to persist it there.
- The partial ranking index uses the contract order: score descending, application time ascending, then application ID ascending. Knocked-out and unscored rows are excluded.

Application-level validation such as full email syntax, weight totals, skill counts, and maximum CV length still belongs at the API boundary. PostgreSQL protects durable cross-request invariants and safe ranges.

## Flyway and rebuild procedure

Flyway applies `V1` and `V2` once and records their checksums in `flyway_schema_history`. Never edit an applied migration; add a new version.

For a disposable local database, rebuild by dropping and recreating the database, then run `flyway migrate`. Production rollback is a reviewed forward migration that restores compatibility; destructive `clean` or automatic down-migrations are not used.

Upgrade verification is performed by applying `V1`, recording existing data, and then applying `V2`. The indexes in `V2` do not rewrite or discard the V1 rows.

Query-plan evidence records PostgreSQL's normal planner choice first. A separate diagnostic disables sequential scans only to prove that `idx_applications_rank` is usable for the ranking query; that forced plan does not establish the normal planner's preference or make a performance claim. The test resets `enable_seqscan` afterward.

## Lab and additional concepts

Lab 5 supports the SQL foundations used here: SQL statement categories (slide 6), selecting tables and columns (slides 7–10), filtering and comparisons (slides 27–45), and deterministic multi-column ordering (slides 47–50). The ranking index follows the same ordered-column idea from slide 49.

Flyway version history, relational constraints, partial/expression indexes, transactions, and isolation go beyond that introductory deck:

- A migration is an immutable, ordered database change so every environment reaches the same schema.
- A constraint rejects invalid state even if concurrent callers or a programming bug bypass application checks.
- An index trades additional write/storage cost for faster reads. A partial index stores only rows relevant to the ranking query.
- A transaction makes a group of changes succeed or fail together. Isolation controls which concurrent changes a transaction may observe; race-sensitive application workflows still need integration tests.
