# Redis: configuration, persistence, pooling and recovery

`docs/API_CONTRACT.md` is the authority for Redis key names and data structures. This document records how
the M1-T04 infrastructure configures Redis 7.4, secures access, pools connections, and exposes recovery hooks
without implementing downstream ranking algorithms or business Lua scripts.

## Service configuration (`compose.yaml`)

- **Image:** `redis:7.4-alpine`
- **Persistence:** AOF enabled (`--appendonly yes --appendfsync everysec`) backed by named volume `redis-data:/data`.
- **Authentication:** `--requirepass ${REDIS_PASSWORD:?Set REDIS_PASSWORD in .env}` (fail-closed if unset); container
  healthcheck uses `REDISCLI_AUTH` rather than passing credentials on CLI arguments.
- **Private networking:** Runs on the private `backend` bridge network; host port is bound strictly to loopback
  `127.0.0.1:${REDIS_PORT:-6379}:6379`.

## Why Redis is not the sole durable copy

Redis AOF with `appendfsync everysec` provides fast local durability across restarts, but up to one second of writes
can be lost on an abrupt host crash, and Redis serves as the low-latency read/leaderboard cache rather than the
system of record. **PostgreSQL** remains the authoritative durable store for jobs, applications, and scores.

## Rebuildable keys and recovery hooks (`com.smarthiring.redis`)

All contract keys defined in `RedisKeySchema` (`job:{id}`, `job:{id}:rank`, `job:{id}:emails`, `job:{id}:changes`,
`job:{id}:hist`, `job:{id}:skills`, `job:{id}:top`, `app:{application_id}`, `jobs:ids`, `jobs:open`) can be
reconstructed from PostgreSQL if Redis is flushed or replaced. Closed job keys receive the contract TTL of 7 days
(`RedisKeySchema.CLOSED_JOB_TTL`).

- `RedisRebuildSource` defines the infrastructure interface that future PostgreSQL-backed recovery modules will implement.
- `RedisRebuildHook` replays `RedisRebuildEntry` snapshots (`HashEntry`, `SetEntry`, `StringEntry`) into Redis and
  reports counts and elapsed time via `RedisRebuildResult`.
- `RedisKeySchema` supports an optional key prefix so future namespace or generation-fencing designs can be layered
  cleanly without altering the public API contract today.

## Client pooling and timeouts (`application.yml` & `RedisInfrastructureConfiguration`)

| Environment variable | Property | Default | Purpose |
| --- | --- | --- | --- |
| `REDIS_HOST` | `smart-hiring.redis.host` | `localhost` | Redis host (`redis` inside Compose) |
| `REDIS_PORT` | `smart-hiring.redis.port` | `6379` | Redis TCP port |
| `REDIS_PASSWORD` | `smart-hiring.redis.password` | *(empty)* | Password for `AUTH` (required in Compose) |
| `REDIS_DATABASE` | `smart-hiring.redis.database` | `0` | Logical DB index |
| `REDIS_CONNECT_TIMEOUT` | `smart-hiring.redis.connect-timeout` | `2s` | Lettuce TCP connect timeout |
| `REDIS_COMMAND_TIMEOUT` | `smart-hiring.redis.command-timeout` | `1s` | Lettuce per-command timeout |
| `REDIS_POOL_MAX_ACTIVE` | `smart-hiring.redis.pool.max-active` | `16` | Max pooled connections (`commons-pool2`) |
| `REDIS_POOL_MAX_IDLE` | `smart-hiring.redis.pool.max-idle` | `8` | Max idle pooled connections |
| `REDIS_POOL_MIN_IDLE` | `smart-hiring.redis.pool.min-idle` | `2` | Min idle pooled connections |
| `REDIS_POOL_MAX_WAIT` | `smart-hiring.redis.pool.max-wait` | `500ms` | Max wait before failing fast on pool saturation |

`LettuceConnectionFactory` sets `shareNativeConnection=false` so pooled connections are genuinely bounded by
`commons-pool2`, and connects lazily on first command so offline Spring context tests pass without a running server.

## Lab First references

- **Lab 7 (`Redis From Zero to Advanced`):** slides `19–31` (data structures, sorted sets, expiry, pipelines/transactions),
  `43–48` (advanced patterns), and `50–60` (Docker, RDB/AOF persistence, security, performance).
- **Redis Clients (`Connecting to Redis from Go, Java and FastAPI`):** slides `16–24` (Java/Lettuce/Spring Data Redis
  and Pub/Sub) and `34–37` (client operations and production checklist).
- **Beyond labs:** Pool saturation testing, fail-closed Compose credential checks, and PostgreSQL rebuild orchestration hooks.

## Local verification commands

```bash
cp .env.example .env                    # set POSTGRES_PASSWORD and REDIS_PASSWORD
bash docker/verify-redis.sh             # auth, loopback bind, AOF, restart & down/up volume persistence
bash docker/verify-connectivity.sh      # full M1-T02 regression
./gradlew test                          # offline unit tests
./gradlew integrationTest               # real Redis 7.4 Testcontainers suite (requires Docker)
./gradlew clean build                   # full verification
```
