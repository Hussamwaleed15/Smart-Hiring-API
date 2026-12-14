# Local environment with Docker Compose

Requires Docker Desktop (or Docker Engine with Compose v2).

## Start

    cp .env.example .env        # then change POSTGRES_PASSWORD
    docker compose up -d --wait
    docker compose ps

## Addresses

| Service | From a container | From the host |
|---|---|---|
| PostgreSQL | postgres:5432 | 127.0.0.1:5432 |
| Redis | redis:6379 | 127.0.0.1:6379 |
| Kafka | kafka:19092 | localhost:9092 |

All services share the private `backend` network. Host ports are bound to 127.0.0.1 only.

## Verify

    bash docker/verify-connectivity.sh

## Application container (optional)

    docker compose --profile app up --build app

The application has no web server yet, so it is expected to start and exit with code 0.
This shows the image runs; it does not show that the application connects to any service.

## Stop

    docker compose down       # keeps PostgreSQL data
    docker compose down -v    # deletes PostgreSQL data

## Limits

- Only PostgreSQL data has a named volume. Redis persistence belongs to M1-T04.
- Kafka topics and messaging contracts belong to M1-T03.
- Flyway migrations are not applied by this setup.
- The password in `.env` takes effect only when the database volume is first created.
