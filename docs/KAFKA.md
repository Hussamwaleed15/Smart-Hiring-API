# Kafka: topics, messages and settings

The Kafka contract in `API_CONTRACT.md` is the authority. This page records how the code follows it and which
choices the contract leaves open.

## Topics

Defined once in `src/main/resources/kafka/topics.csv`. Docker Compose creates them from that file
(`docker compose run --rm kafka-init`), and the Java tests read the same file.

| Topic | Key | Partitions | Retention | Max message | Purpose |
|---|---|---|---|---|---|
| `applications` | `application_id` | 24 | 7 days | 1 MiB | One accepted application per message |
| `rescore` | `job_id` | 1 | 7 days | 64 KiB | One re-score request; one coordinator consumes it |
| `applications.dlt` | `application_id` | 1 | 14 days | 1 MiB | Messages that cannot be processed |
| `rescore.dlt` | `job_id` | 1 | 14 days | 64 KiB | Same, for re-score requests |

Contract values: topic names, keys, 24 partitions, consumer group `scoring-workers`, and a message limit of at least
256 KB (a CV can have 100 000 characters). Choices made here, not in the contract: the dead-letter topics, the
`rescore` partition count (1, because one coordinator reads it), retention periods, the limit of 1 MiB, and the group
name `rescore-coordinator`. Replication factor is 1 because the local setup has one broker; production needs 3.

Topic auto-creation is off. A producer that mistypes a topic name fails instead of silently creating a new topic.

## Messages (schema version 1)

* `applications`: the Application of the API contract plus `job_id` and `received_at`. Classes: `ApplicationMessage`, `Candidate`.
* `rescore`: `{"job_id": 2001, "version": 2}`. Class: `RescoreMessage`.
* The JSON is exactly the contract. The schema version is a Kafka **header**, `schema-version: 1`, so the value is unchanged.
  A message without the header is read as version 1, because a producer that follows only the public contract does not send it.
* Reading ignores unknown fields, so a producer can add a field without breaking consumers.
  A change that removes or renames a field, or changes its meaning, needs `schema-version: 2` and a consumer that handles both.
* `MessageFormatException` means the message is permanently unreadable (bad JSON, missing required field, unsupported version).

## Client settings (`KafkaClientConfig`)

| Setting | Value | Why |
|---|---|---|
| Producer `acks` | `1` | Contract. The leader confirms; fastest option that still confirms |
| Producer `linger.ms`, `compression.type` | `5`, `lz4` | Contract. Small batches, less network |
| Producer `enable.idempotence` | `false` | It requires `acks=all`. Duplicates are removed by the consumer |
| Consumer `enable.auto.commit` | `false` | The worker commits after it has stored the result |
| Consumer `auto.offset.reset` | `earliest` | A new group reads the topic from the start (replay) |

## Delivery and duplicates

Kafka gives **at-least-once** delivery here. A worker reads a message, stores the result, then commits the offset.
If it crashes between storing and committing, the message is delivered again. A producer retry can also write a message twice.
So the consumer must be **idempotent**: processing rule 1 says a repeated `application_id` is ignored. The tests show both
sides: Kafka delivers a duplicate twice, and one effect remains after the consumer checks `application_id`.

Ordering exists only inside a partition. All messages with the same key go to the same partition, so one application's
messages stay in order, and different applications spread over all 24 partitions (a hot job does not overload one).
`KeyPartitioning` reproduces Kafka's rule (murmur2 of the key bytes, modulo the partition count) and the integration test
checks that the real broker agrees.

## Retry and dead-letter policy (for the worker, M4-T05)

1. A `MessageFormatException` is not retried. Publish the original bytes unchanged to `<topic>.dlt` with headers
   `dlt-error` (class and message), `dlt-source-partition` and `dlt-source-offset`, then commit.
2. A temporary failure (PostgreSQL or Redis unreachable) is retried with growing waits (1 s, 2 s, 4 s ...). After 5 attempts
   treat it like case 1.
3. Never commit an offset before the result is stored.
4. Dead-letter topics are read by a person. Fix the cause, then re-publish the message to its source topic.

## Replay

Replay means reading old messages again. Start a consumer with a **new group id** and `earliest`, or reset the offsets of
an existing group while its workers are stopped:

    docker compose exec kafka /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server kafka:19092 \
      --group scoring-workers --topic applications --reset-offsets --to-earliest --execute

Replay is safe because of idempotency by `application_id` and the version rule (a score replaces the stored one only if
its `job_version` is higher or equal). Messages older than the retention period are gone.

## Local use

    docker compose up -d --wait
    docker compose run --rm kafka-init           # creates the topics, safe to repeat
    bash docker/verify-kafka-topics.sh           # evidence for the topics
    ./gradlew test                               # unit tests, no Docker
    ./gradlew integrationTest                    # real broker through Testcontainers, needs Docker
    ./gradlew build                              # both

Changing `topics.csv` does not alter a topic that already exists. For local work remove the topic and run `kafka-init`
again, or `docker compose down -v`.

If Testcontainers reports "client version 1.32 is too old" with a very new Docker Engine (29 or later), the Testcontainers
version is too old for that Docker. Update it, or as a temporary local workaround add `"min-api-version": "1.24"` to the
Docker daemon settings and restart Docker.
