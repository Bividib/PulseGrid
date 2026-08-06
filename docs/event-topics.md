# Solace Topics And Queues

Topics are semantic addresses. Durable queues subscribe to topics and are consumed by services. The shared Java constants in `common/messaging` and `infra/solace/bootstrap.sh` must remain aligned.

`docker compose up` runs the one-shot `solace-init` service before the control plane or workers. It provisions the dedicated `pulsegrid` Message VPN, application users, queues, dead-message handling, and subscriptions through SEMP v2.

## Credentials

| Client | Username | Environment variable |
| --- | --- | --- |
| Control plane | `pulsegrid-control-plane` | `SOLACE_CONTROL_PLANE_USERNAME` / `SOLACE_CONTROL_PLANE_PASSWORD` |
| Worker agents | `pulsegrid-worker` | `SOLACE_WORKER_USERNAME` / `SOLACE_WORKER_PASSWORD` |

Both users use the `pulsegrid-app` client profile and ACL profile by default. Local defaults are intentionally simple and must be replaced outside local development.

## Durable Queues

| Queue | Access | Purpose |
| --- | --- | --- |
| `q.pulsegrid.global-scheduler` | non-exclusive | Job queue/retry wakeups, capacity reports, placement rejections |
| `q.pulsegrid.cluster.eu` | non-exclusive | EU regional placement/cancel commands and worker lifecycle events |
| `q.pulsegrid.cluster.am` | non-exclusive | Americas regional placement/cancel commands and worker lifecycle events |
| `q.pulsegrid.worker.eu.worker-eu-a` | exclusive | Commands for EU worker A |
| `q.pulsegrid.worker.eu.worker-eu-b` | exclusive | Commands for EU worker B |
| `q.pulsegrid.worker.eu.worker-eu-c` | exclusive | Commands for EU worker C |
| `q.pulsegrid.worker.am.worker-am-a` | exclusive | Commands for Americas worker A |
| `q.pulsegrid.worker.am.worker-am-b` | exclusive | Commands for Americas worker B |
| `q.pulsegrid.metrics` | non-exclusive | All PulseGrid events for metrics/heartbeat processing |
| `q.pulsegrid.dlq` | non-exclusive | Broker-level dead messages |

Application queues use five delivery attempts and route eligible undeliverable messages to `q.pulsegrid.dlq`.
Browser realtime updates are projected from durable PostgreSQL `job_events` records and broadcast over WebSockets; they do not use a durable Solace queue.

## Topic Families

```text
pulsegrid/job/queued/v1
pulsegrid/job/retrying/v1
pulsegrid/job/dead-lettered/v1

pulsegrid/command/cluster/{region}/place-attempt/v1
pulsegrid/command/cluster/{region}/cancel-attempt/v1

pulsegrid/command/worker/{region}/{workerId}/run-attempt/v1
pulsegrid/command/worker/{region}/{workerId}/cancel-attempt/v1

pulsegrid/worker/{region}/{workerId}/heartbeat/v1
pulsegrid/worker/{region}/{workerId}/unhealthy/v1

pulsegrid/attempt/{region}/{workerId}/started/v1
pulsegrid/attempt/{region}/{workerId}/completed/v1
pulsegrid/attempt/{region}/{workerId}/failed/v1
pulsegrid/attempt/{region}/{workerId}/cancelled/v1

pulsegrid/cluster/{region}/capacity-snapshot/v1
pulsegrid/cluster/{region}/placement-rejected/v1

pulsegrid/ui/user/{userId}/job/{jobId}/status/v1
```

## Message Envelope

JSON messages use the shared `EventEnvelope<T>` contract:

```json
{
  "eventId": "f45cd00f-6eaf-4ac1-8662-d7e276f9ec5c",
  "eventType": "job.queued",
  "version": "v1",
  "correlationId": "8fcbe8f2-fc7a-4d6a-8930-aa63e6b75afb",
  "occurredAt": "2026-06-20T12:00:00Z",
  "payload": {}
}
```

The outbox event ID and envelope event ID are the same. JMS messages also carry
`pulsegrid_message_id`, `pulsegrid_correlation_id`, `pulsegrid_message_type`, and
`pulsegrid_message_version` properties. Consumers must validate the envelope type,
version, and typed payload before dispatching to domain or execution code.

The polling outbox provides at-least-once delivery. Rows are claimed with a short
availability lease, published outside the database transaction, and then marked
`PUBLISHED`. Failures become `FAILED` with capped exponential backoff; exhausted
messages become application-level `DEAD_LETTER` rows. A broker publish followed by
a database failure can produce a duplicate, so consumers must use the stable
message ID for idempotency.

The beginning implementation publishes heartbeats persistently because the control plane consumes them from `q.pulsegrid.metrics`. A later optimization may use direct topic subscriptions for ephemeral heartbeat delivery. Commands and lifecycle/outbox events remain persistent.

## Verification

Broker Manager is available at `http://localhost:8081` by default. The SEMP configuration API is available under:

```text
http://localhost:8081/SEMP/v2/config
```

Inspect queues:

```powershell
curl.exe -u admin:admin "http://localhost:8081/SEMP/v2/config/msgVpns/pulsegrid/queues?count=100"
```
