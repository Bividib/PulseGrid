# Architecture

Authenticated browser requests use an opaque `pulsegrid_session` cookie backed by the standard Spring Session JDBC tables. Controllers derive ownership from `PulseGridPrincipal`; job queries and actions join through `job_submissions.user_id`. REST/PostgreSQL snapshots remain authoritative. Authenticated WebSocket connections are indexed by owner UUID and receive only advisory events for that owner, causing query invalidation and refetch.

PulseGrid starts as one modular control-plane service plus multiple worker-agent processes.

PostgreSQL stores durable truth. Solace PubSub+ carries commands and events. Worker agents run containers and send lifecycle signals through Solace; regional managers validate and persist those signals.

Infrastructure initialization is part of Compose:

```text
postgres -> postgres-migrate -> control-plane
solace -> solace-init -> control-plane/workers
```

`postgres-migrate` runs Flyway before application startup. `solace-init` uses SEMP v2 to create the `pulsegrid` Message VPN, client identities, queues, subscriptions, and dead-message routing.

Local endpoints:

```text
PostgreSQL:     localhost:5432
Solace SEMP/UI: http://localhost:8081
Solace SMF:     localhost:55555
Control plane:  http://localhost:8080
Frontend:       http://localhost:5173
```

## Trust and consistency boundaries

Unsafe browser mutations require CSRF and derive the owner exclusively from the authenticated session. Another owner's job-shaped resource deliberately returns 404. OAuth identities link only through provider subject or a provider-verified normalized email; provider tokens are not stored in public projections.

The outbox commits a durable domain change and publish intent in one database transaction. Publishers and consumers are retryable, so handlers use durable state, generation/fencing checks, and idempotent terminal transitions. WebSocket delivery contains sanitized advisory projections; clients refetch REST after events or reconnect.

Worker agents have Docker-socket authority and are therefore trusted infrastructure. The image regex is defense in depth at admission and execution, not an untrusted multi-tenant sandbox. Artifact paths are resolved beneath the configured root, bounded by bytes/lines, and never exposed to clients.

## Module ownership

Controllers validate/map HTTP only. Auth services own account/session resolution, repositories/read models own SQL, scheduler policy classes rank immutable candidates, regional services own placement/lifecycle transitions, and projection/realtime components sanitize before delivery. PostgreSQL migrations are append-only after release.
