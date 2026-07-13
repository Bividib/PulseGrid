# Failure modes and local recovery exercises

These exercises are for the loopback-only Compose stack. They use no public chaos endpoint, default to inactive, and are repeatable. Before each exercise, record the target job and `docker compose ps`; after it, verify `/actuator/health`, job detail, workers, and outbox gauges. Never run destructive Docker commands against unrelated projects.

## Worker loss and heartbeat expiry

Stop one idle worker with `docker compose stop worker-eu-a`, wait longer than the configured stale interval, and verify it becomes stale/ineligible while the other workers continue. Restore it with `docker compose start worker-eu-a`; heartbeat sequence and freshness must recover without duplicate capacity. Cleanup: wait until the worker is fresh.

## Broker outage and outbox recovery

Stop Solace with `docker compose stop solace`, submit or cancel a job, and verify an outbox row remains pending/failed with increasing bounded attempts while the API remains healthy. Start it with `docker compose start solace`, wait for broker health, then run `docker compose start solace-init` if the broker volume was reset. The outbox must publish once and converge without duplicating a durable transition.

## Nonzero exit, timeout, and cancellation race

- Nonzero exit: submit trusted `alpine:3.20` with command `exit 7`; expect a terminal failure and bounded user-facing reason.
- Timeout: submit `alpine:3.20` with command `sleep 30` and a shorter timeout; expect timeout, released allocation, and no running execution container.
- Cancellation race: submit a short sleep, cancel as it reaches running, and repeat once after it becomes terminal. The first must converge to one terminal result; the second must be idempotent or a stable conflict, never resurrect work.

Cleanup: confirm no `pulsegrid-*` execution container for the attempt remains and the worker's available capacity returns.

## Placement rejection, retry, and dead letter

Submit a request larger than every worker to prove admission/placement rejection without allocation. For retry behavior, submit an allowed image that exits nonzero with `maxRetries` greater than zero; observe retry backoff and eventual exhaustion/dead letter according to the configured limit. Do not alter database rows manually to force state.

## Duplicate/stale lifecycle messages

Run `JdbcAttemptLifecycleRepositoryTest`, `JdbcRegionalPlacementRepositoryTest`, and the recovery tests from the backend Maven root. They replay duplicate and stale generations against PostgreSQL and prove idempotency/fencing without exposing a production message-injection endpoint.

## Missing logs and realtime disconnect

Missing artifact behavior is covered by the bounded runtime-reader tests; a missing file returns `available=false` and no host path. For realtime recovery, stop the control plane while a detail page is open, restart it, and verify the reconnect indicator clears and REST refetch produces the durable latest state.

## Expected invariants

- PostgreSQL remains the source of truth; broker and WebSocket delivery may be delayed or duplicated.
- Heartbeat expiry removes a worker from eligibility.
- Leases, fencing tokens, and assignment generations reject stale work.
- Every terminal path releases capacity exactly once.
- Session expiry requires sign-in and clears private browser cache.
- Logs and API errors never return a host path, upstream OAuth payload, stack trace, token, or credential.
