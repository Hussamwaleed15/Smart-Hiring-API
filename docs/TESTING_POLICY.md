# Testing Policy

Tests are evidence, not intentions. Never report success without executing the command and retaining its result.

## Required layers

- Unit tests for validation, scoring and deterministic transformations.
- Contract tests for every request, response, status code and error shape.
- Integration tests for PostgreSQL, Redis and Kafka behavior.
- Failure tests for acceptance recovery, duplicates, stale versions and restart recovery.
- End-to-end tests for the GUI and all core workflows.
- Load tests against contract performance targets.

## Official scripts

The contract names `scripts/simulator.py`, `scripts/watch.py`, and `scripts/mock_server.py`. They were not present in the accessible source set. Their behavior is described by the contract, but exact compatibility cannot be certified until the official files are obtained and run.

## Completion gate

A task is verified only when its acceptance criteria map to executed tests with recorded results. The package contains no executed project tests because implementation has not begun.
