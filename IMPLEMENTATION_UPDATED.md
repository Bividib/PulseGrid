# PulseGrid Implementation Handoff — Updated Architecture

## 0. Purpose

This document is the updated implementation handoff for **PulseGrid**. It replaces the earlier Python/FastAPI + Redis Streams plan with the revised design decisions from the architecture discussion.

PulseGrid is a local-first, event-driven, distributed research job scheduler. Users submit containerized compute jobs. The platform persists durable job state, routes jobs to regional clusters, assigns work to logical worker agents, runs real Docker containers, streams status updates to the dashboard, and recovers from worker/cluster failures using heartbeats, leases, retries, and dead-letter handling.

The final project should demonstrate:

- Job submission and durable job state management.
- Global scheduling across multiple regional clusters.
- Local placement inside each regional cluster.
- Worker heartbeats and in-memory worker registries.
- Worker leases, fencing tokens, retries, and recovery.
- Event-driven communication through **Solace PubSub+**.
- Reliable database-to-broker publishing using the transactional outbox pattern.
- Docker-based worker execution.
- Live dashboard updates through WebSockets.
- Clean modular architecture that can later be split into microservices.

The implementation should not overbuild the first version as many separate deployable microservices. Instead, build a **modular control-plane service** plus separate worker agents. Keep module boundaries clean so components can be extracted into independent services later.

---

## 1. Updated Non-Negotiable Product Decisions

Use these decisions unless explicitly changed later.

### Core stack

- **Backend language:** Java 21.
- **Backend framework:** Spring Boot.
- **Build tool:** Maven, using a multi-module monorepo.
- **Frontend:** React + Vite + TypeScript.
- **Database:** PostgreSQL.
- **Database migrations:** Flyway.
- **Messaging/event broker:** Solace PubSub+ software broker running in Docker.
- **Java messaging API:** JMS through Spring JMS / Solace JMS.
- **Worker execution:** Java worker agents using Docker through a Java Docker client.
- **Realtime updates:** WebSocket endpoint from the control plane to the React dashboard.
- **Observability:** Spring Boot Actuator + Micrometer + Prometheus-compatible metrics.
- **Optional ML later:** separate Python service, not part of the initial backend.

### Architecture decisions

- PostgreSQL is the **durable source of truth**.
- Solace is the **event broker / command bus / pub-sub backbone**.
- Use the **transactional outbox pattern** for reliable database-to-broker publishing.
- Do not use CDC/Debezium in the first version.
- Workers should not need direct PostgreSQL access in the final design.
- Workers emit heartbeats, lifecycle events, and completion/failure events through Solace. Raw stdout/stderr logs are written to local files in the standalone version.
- Regional Cluster Managers consume worker events and persist important state transitions to PostgreSQL.
- Worker heartbeat state is kept in an in-memory Worker Registry inside the Regional Cluster Manager.
- Do not store every heartbeat in PostgreSQL.
- Store only meaningful worker state transitions, assignments, attempts, job status, and outbox events in PostgreSQL.
- Docker logs can be stored as local files for the standalone project; do not create a `job_logs` table initially.
- Keep benchmarking and ML tables out of the first schema.
- Use one-shot scheduling through `job_submissions.scheduled_for`; do not add a recurring `job_schedules` table yet.

---

## 2. Logical Architecture

The logical architecture is service-oriented, but the first implementation should group many logical components into one deployable control-plane application.

```text
React Dashboard / CLI
        ↓
Edge Gateway / Load Balancer
        ↓
PulseGrid Control Plane
        ├── API module
        ├── Outbox Publisher module
        ├── Global Scheduler module
        ├── Regional Cluster Manager module(s)
        ├── Worker Registry module
        ├── Resource Manager module
        ├── Recovery Service module
        ├── UI Projection module
        └── Realtime Gateway module
        ↓ reads/writes durable state
PostgreSQL

PulseGrid Control Plane
        ↓ publishes/consumes events and commands
Solace PubSub+ Broker
        ↕
Worker Agent processes
        ↓
Docker Containers
```

### Deployment model for local development

Run these as separate containers/processes:

```text
frontend
control-plane
worker-eu-a
worker-eu-b
worker-eu-c
worker-am-a
worker-am-b
postgres
solace
```

Optional later:

```text
nginx or traefik
prometheus
grafana
ml-service
```

### Why modular control plane instead of full microservices initially?

The design has microservice-style boundaries, but implementing every box as a separate service from day one adds unnecessary complexity:

- service discovery
- versioning between services
- many containers
- harder debugging
- harder integration tests
- duplicated configuration
- distributed tracing overhead

The first implementation should be:

```text
Control Plane service:
  API, outbox publisher, global scheduler, regional cluster manager,
  recovery, projection, and realtime gateway as internal modules.

Worker Agent service:
  separate process, instantiated multiple times to simulate worker nodes.
```

This keeps the implementation manageable while preserving clean extraction boundaries.

---

## 3. Edge Gateway and Load Balancer

The high-level design should include an edge component in front of the control plane.

For local development this can be omitted, or implemented with Nginx/Traefik later.

### Responsibilities

```text
Edge Gateway / Load Balancer
- routes browser traffic to the control plane
- terminates TLS in production-like deployment
- handles CORS/rate limiting if desired
- routes REST requests
- supports WebSocket upgrade traffic
- performs health-check-based load balancing if multiple control-plane instances exist
```

### Routing

```text
/api/*  → Control Plane REST API
/ws     → Control Plane WebSocket endpoint
/       → React frontend or static hosting
```

The API module inside the control plane still owns business logic. The edge gateway is not the domain API; it is traffic management.

---

## 4. Event-Driven Architecture

### Main rule

```text
PostgreSQL records what is true.
Solace tells services that something changed.
```

### Reliable publishing flow

All important state transitions should follow this pattern:

```text
Service updates PostgreSQL state
        ↓
Service inserts outbox_events row in the same transaction
        ↓
Outbox Publisher polls unpublished outbox rows
        ↓
Outbox Publisher publishes to Solace through JMS
        ↓
Outbox Publisher marks the row as published
        ↓
Consumers react to the message
```

The outbox applies to services that first commit state to PostgreSQL. Worker-originated signals are different: worker agents do not write to PostgreSQL, so they publish lifecycle events directly to Solace using durable delivery where needed. The Regional Cluster Manager then consumes those events, validates fencing tokens/leases, and persists important state transitions.

This prevents the dual-write problem:

```text
DB commit succeeds but broker publish fails
or
broker publish succeeds but DB transaction rolls back
```

### Outbox scalability decision

For this project, use a simple polling outbox publisher.

Implementation notes:

- Use batch polling.
- Use `FOR UPDATE SKIP LOCKED`.
- Allow multiple outbox publisher instances later.
- Keep payloads small.
- Archive/delete old published rows later if needed.
- Do not use CDC/Debezium in the first implementation.

Example polling query shape:

```sql
SELECT *
FROM outbox_events
WHERE status = 'PENDING'
  AND available_at <= now()
ORDER BY created_at
LIMIT 500
FOR UPDATE SKIP LOCKED;
```

---

## 5. Solace Topics and Queues

Use Solace PubSub+ as the event broker and command bus.

### Important conceptual distinction

```text
Topic = semantic address that producers publish to.
Queue = durable mailbox that subscribes to topics and is consumed by services.
```

### Core durable queues

```text
q.pulsegrid.global-scheduler
q.pulsegrid.cluster.eu
q.pulsegrid.cluster.am
q.pulsegrid.worker.eu.worker-a
q.pulsegrid.worker.eu.worker-b
q.pulsegrid.worker.eu.worker-c
q.pulsegrid.worker.am.worker-a
q.pulsegrid.worker.am.worker-b
q.pulsegrid.realtime
q.pulsegrid.metrics
q.pulsegrid.dlq
```

### Example internal topics

```text
pulsegrid/job/queued/v1
pulsegrid/job/retrying/v1
pulsegrid/job/dead-lettered/v1
pulsegrid/command/cluster/{region}/place-attempt/v1
pulsegrid/command/worker/{region}/{worker_id}/run-attempt/v1
pulsegrid/command/worker/{region}/{worker_id}/cancel-attempt/v1
pulsegrid/worker/{region}/{worker_id}/heartbeat/v1
pulsegrid/worker/{region}/{worker_id}/unhealthy/v1
pulsegrid/attempt/{region}/{worker_id}/started/v1
pulsegrid/attempt/{region}/{worker_id}/completed/v1
pulsegrid/attempt/{region}/{worker_id}/failed/v1
pulsegrid/cluster/{region}/capacity-snapshot/v1
pulsegrid/cluster/{region}/placement-rejected/v1
pulsegrid/ui/user/{user_id}/job/{job_id}/status/v1
```

### Delivery style

Use two categories of messages:

#### Ephemeral / non-persistent topic messages

Use for high-frequency non-critical messages where only the latest state matters:

```text
worker heartbeats
worker live capacity snapshots
noisy utilization updates
```

If one heartbeat is lost, the next one will arrive soon.

#### Guaranteed / durable messages

Use for critical lifecycle events and commands:

```text
job queued
cluster place-attempt command
worker run-attempt command
attempt started
attempt completed
attempt failed
dead-letter event
```

These events affect durable system state and should not be silently lost.

---

## 6. Global Scheduler

The Global Scheduler is the global brain of PulseGrid.

It does not choose individual workers. It chooses:

```text
1. which queued job should be considered next
2. which regional cluster should receive that job
```

### Inputs

- `q.pulsegrid.global-scheduler` messages.
- Queued jobs from PostgreSQL.
- Cluster summaries from PostgreSQL.
- Cluster capacity events from Solace.

### Responsibilities

```text
- consume job queued/retrying events
- periodically tick as a safety net
- select next job from global queue
- evaluate healthy clusters
- respect region_mode: ANY, PREFER, REQUIRE
- select target cluster
- create a new job attempt with `cluster_id` for each scheduling try
- set jobs.current_attempt_id
- write outbox command to selected regional cluster
```

### Global selection policies

Selection policies answer:

```text
Which queued job should we try to run next?
```

Initial policies:

```text
FIFO
Priority
Shortest Job First
Deadline-aware / least slack
Fair-share later
Backfilling later
Adaptive later
```

### Cluster selection policy

Cluster selection answers:

```text
Which regional cluster should receive this job?
```

Hard filters:

```text
cluster is healthy
cluster is not draining
cluster satisfies required region if region_mode = REQUIRE
cluster supports required tags/capabilities
cluster has enough aggregate capacity estimate
```

Soft scoring:

```text
preferred region bonus
available capacity bonus
queue depth penalty
reliability bonus
cost penalty later
data locality bonus later
```

### Region behavior

Use:

```text
region_mode = ANY | PREFER | REQUIRE
```

- `REQUIRE`: only the specified region is allowed.
- `PREFER`: try the preferred region, but allow fallback.
- `ANY`: choose the best feasible cluster.

Do not default purely to the nearest cluster to the user's laptop. For batch compute, the default should be best feasible cluster based on capacity, queue depth, reliability, data locality, and policy.

---

## 7. Regional Cluster Manager

The Regional Cluster Manager is the local brain for one region.

Example:

```text
Regional Cluster Manager - EU
```

It receives a routed attempt from the Global Scheduler and chooses the exact worker inside that region.

### Responsibilities

```text
- consume cluster-level placement commands
- maintain in-memory worker registry
- consume worker heartbeats
- consume worker lifecycle events
- compute local resource availability
- choose exact worker for routed attempts
- reserve worker resources in PostgreSQL
- emit worker run/cancel commands
- detect unhealthy workers
- recover expired/lost attempts
- publish capacity snapshots upward
```

### Internal modules

```text
Regional Cluster Manager
├── Cluster Command Consumer
├── Placement Orchestrator
├── In-Memory Worker Registry
├── Heartbeat Consumer
├── Worker Lifecycle Event Consumer
├── Resource Manager
├── Local Scheduler / Placement Policy Engine
├── Assignment Binder
├── Lease / Fencing Manager
├── Recovery Service
└── Capacity Reporter
```

### Core placement flow

```text
q.pulsegrid.cluster.eu
        ↓
Cluster Command Consumer
        ↓
Placement Orchestrator
        ↓
Resource Manager reads Worker Registry
        ↓
Local Scheduler scores feasible workers
        ↓
Assignment Binder writes PostgreSQL transaction
        ↓
outbox event for worker run command
        ↓
Outbox Publisher
        ↓
Solace
        ↓
q.pulsegrid.worker.eu.worker-a
        ↓
Worker Agent
```

### Worker Registry

The Worker Registry is in memory and stores live worker snapshots:

```text
worker_id
cluster_id
last_seen_at
heartbeat_sequence
status
available_cpu
available_memory_mb
available_vram_mb
running_attempt_id
tags
current_load
```

Do not store every heartbeat in PostgreSQL.

PostgreSQL should store only meaningful transitions:

```text
worker registered
worker became unhealthy
worker recovered
worker went offline
worker drain requested
cluster capacity snapshot
```

### Resource Manager

The Resource Manager uses the Worker Registry for fast live state and PostgreSQL for durable allocations.

It filters workers by:

```text
healthy status
heartbeat freshness
not draining
enough CPU
enough memory
enough VRAM if required
tags/capabilities
```

### Local placement policies

Placement policies answer:

```text
Which worker should run this routed attempt?
```

Initial policies:

```text
First-fit
Least-loaded
Best-fit / bin-packing
Spread
Earliest-finish-time
Locality-aware later
Reliability-aware later
Adaptive later
```

### Assignment Binder

The Assignment Binder performs the safe PostgreSQL commit:

```text
BEGIN

lock job_attempt row
lock chosen worker row if needed
recompute active allocations
verify attempt is still routed to this cluster
verify job/attempt not cancelled
verify worker is still healthy
verify resources still fit
create resource_allocation
set attempt.worker_id
set attempt.status = ASSIGNED
set attempt.lease_expires_at
increment/set attempt.assignment_generation
set attempt.fencing_token
set jobs.status = SCHEDULED
write job_event
write outbox event for worker run command

COMMIT
```

---

## 8. Worker Agents

Worker Agents are separate processes that simulate logical worker nodes.

### Responsibilities

```text
- consume worker-specific command queue
- emit heartbeats to Solace
- run Docker containers
- write stdout/stderr to local log files
- emit lifecycle events to Solace
- emit completion/failure events to Solace
- stop/kill containers on timeout/cancel
```

### Worker-to-database rule

Workers should not need direct PostgreSQL access in the final design.

Use:

```text
Worker Agent → Solace → Regional Cluster Manager → PostgreSQL
```

### Fencing token rule

Because workers do not verify assignments in PostgreSQL directly, commands include a fencing token.

Worker run command example:

```json
{
  "command_id": "cmd-789",
  "job_id": "job-456",
  "attempt_id": "att-123",
  "worker_id": "eu-worker-a",
  "attempt_number": 2,
  "assignment_generation": 1,
  "fencing_token": "token-xyz",
  "image": "python:3.11",
  "command": "python /workspace/examples/sleep_job.py --seconds 10",
  "cpu": 1,
  "memory_mb": 512,
  "timeout_seconds": 60
}
```

Every worker lifecycle event must include the same fencing token and assignment generation.

The Regional Cluster Manager validates:

```text
attempt is still active
worker is still the owner
fencing token matches
lease is still valid
no newer attempt has superseded it
```

Stale events are ignored.

---

## 9. Recovery Service

Recovery is owned locally by the Regional Cluster Manager for worker-level failures.

### Simple rule

```text
A missing heartbeat makes a worker unhealthy.
An expired lease makes an attempt lost.
A lost attempt triggers retry or dead-letter.
```

### Arrows in the architecture

```text
Worker Heartbeat Topic → Heartbeat Consumer → Worker Registry
Worker Registry → Health Monitor / Recovery Service
Recovery Service → PostgreSQL
Recovery Service → PostgreSQL outbox_events
Outbox Publisher → Solace
```

### Worker heartbeat timeout flow

```text
Worker stops heartbeating
        ↓
Health Monitor checks the Worker Registry and sees `last_seen_at` is too old
        ↓
Health Monitor marks worker SUSPECT/UNHEALTHY in memory
        ↓
Recovery Service persists meaningful state transition
        ↓
PostgreSQL worker.status = UNHEALTHY/OFFLINE
        ↓
outbox event: worker.unhealthy
        ↓
Outbox Publisher publishes event
```

### Attempt recovery flow

Recovery Service queries PostgreSQL for active attempts on the failed worker:

```text
ASSIGNED
STARTING
RUNNING
CANCEL_REQUESTED
```

For each active attempt:

```text
if lease_expires_at has not passed:
    wait

if lease_expires_at has passed:
    mark attempt LOST
    release resource allocation
    increment retry_count if retries remain
    retry locally, reroute globally, or dead-letter
```

### Retry destination policy

```text
If worker failed but cluster is still healthy:
  retry in the same regional cluster.

If the entire cluster is unhealthy or placement repeatedly fails:
  return the job to the global scheduler queue.

If region_mode = REQUIRE:
  do not route outside required region.

If retries are exhausted:
  mark job DEAD_LETTER.
```

### Periodic sweep

Recovery should not rely only on events. It should also periodically scan PostgreSQL for expired leases and stuck attempts.

---

## 10. Realtime Dashboard Updates

The dashboard uses two paths.

### Command/query path

```text
React Dashboard → REST API → PostgreSQL
```

Used for:

```text
submit job
cancel job
view job detail
list workers
switch policy
```

### Live update path

```text
Backend events
        ↓
Solace
        ↓
UI Projection module
        ↓
UI-safe events
        ↓
Realtime Gateway
        ↓
WebSocket
        ↓
React Dashboard
```

### UI Projection module

The UI Projection module consumes internal backend events and produces safe user-facing events.

It should:

```text
filter sensitive fields
convert backend event schemas to UI schemas
batch noisy updates
avoid sending every raw heartbeat
publish user/job-specific UI updates
```

### Realtime Gateway

The Realtime Gateway:

```text
accepts WebSocket connections
tracks user subscriptions
pushes only relevant events
supports reconnects
uses REST snapshots for recovery
```

### Scaling note

For the standalone project, one projection module and one realtime gateway are enough.

Production scaling path:

```text
UI Projection Service Pool
Realtime Gateway Pool
queues partitioned by region/user shard/gateway instance
batch log events
REST snapshot + WebSocket delta recovery
```

---

## 11. Corrected Database Schema

This is the current recommended minimal schema. It intentionally avoids unnecessary audit/benchmark/ML tables.

### Tables to include now

```text
users
job_submissions
jobs
job_attempts
clusters
workers
resource_allocations
job_events
outbox_events
```

### Tables intentionally omitted for now

```text
job_logs
job_schedules
global_scheduler_decisions
regional_placement_decisions
processed_messages
benchmark_runs
benchmark_results
runtime_predictions
failure_predictions
```

Rationale:

- Logs are local files referenced by `job_attempts.stdout_path` and `job_attempts.stderr_path`.
- One-shot scheduling uses `job_submissions.scheduled_for`.
- Decision breakdowns can be application logs initially.
- Consumer idempotency is handled by state transitions, fencing tokens, and unique command/event IDs rather than a generic `processed_messages` table.
- Benchmarking and ML are later features.

---

### users

```text
id UUID PK
username TEXT UNIQUE
email TEXT UNIQUE
password_hash TEXT
created_at TIMESTAMPTZ
updated_at TIMESTAMPTZ
```

---

### job_submissions

Represents what the user asked the system to run.

```text
id UUID PK
user_id UUID FK → users.id
name TEXT
image TEXT
command TEXT
environment JSONB
preferred_region TEXT NULL
region_mode TEXT      -- ANY, PREFER, REQUIRE
requested_cpu INTEGER
requested_memory_mb INTEGER
requested_vram_mb INTEGER NULL
priority INTEGER
timeout_seconds INTEGER
max_retries INTEGER
estimated_runtime_seconds INTEGER NULL
scheduled_for TIMESTAMPTZ NULL
tags JSONB
created_at TIMESTAMPTZ
```

---

### jobs

Represents current runtime state.

```text
id UUID PK
submission_id UUID FK → job_submissions.id
status TEXT
current_attempt_id UUID NULL      -- references job_attempts.id after an attempt is created
retry_count INTEGER DEFAULT 0
queued_at TIMESTAMPTZ NULL
routed_at TIMESTAMPTZ NULL
started_at TIMESTAMPTZ NULL
finished_at TIMESTAMPTZ NULL
last_error TEXT NULL
created_at TIMESTAMPTZ
updated_at TIMESTAMPTZ
```

Do **not** store `selected_cluster_id` here. It is inferred through:

```text
jobs.current_attempt_id → job_attempts.cluster_id
```

Do **not** store `worker_id` here. It is inferred through:

```text
jobs.current_attempt_id → job_attempts.worker_id
```

`current_attempt_id` is nullable because a job may be created/queued before any attempt exists.

Implementation note: because `jobs.current_attempt_id` points to `job_attempts.id` and `job_attempts.job_id` points back to `jobs.id`, enforce this carefully. For the first version, it is acceptable to keep `current_attempt_id` as a nullable UUID and enforce "current attempt belongs to this job" in the transactional application logic. Later, add a deferrable foreign key or trigger if desired.

---

### job_attempts

Represents one execution attempt for a job.

```text
id UUID PK
job_id UUID FK → jobs.id
attempt_number INTEGER
status TEXT
cluster_id UUID NULL FK → clusters.id
worker_id UUID NULL FK → workers.id
assignment_generation INTEGER DEFAULT 0
fencing_token TEXT NULL
lease_expires_at TIMESTAMPTZ NULL
container_id TEXT NULL
stdout_path TEXT NULL
stderr_path TEXT NULL
started_at TIMESTAMPTZ NULL
finished_at TIMESTAMPTZ NULL
exit_code INTEGER NULL
failure_reason TEXT NULL
peak_memory_mb INTEGER NULL
peak_vram_mb INTEGER NULL
elapsed_seconds FLOAT NULL
created_at TIMESTAMPTZ
updated_at TIMESTAMPTZ
```

Keep `cluster_id` here because there is a real intermediate state:

```text
ROUTED_TO_CLUSTER:
  cluster_id known
  worker_id still null
```

---

### clusters

Represents regional cluster identity and last durable summary.

```text
id UUID PK
name TEXT
region TEXT UNIQUE
status TEXT           -- HEALTHY, UNHEALTHY, DRAINING, OFFLINE
total_cpu INTEGER NULL
total_memory_mb INTEGER NULL
total_vram_mb INTEGER NULL
capacity_snapshot JSONB NULL
last_capacity_report_at TIMESTAMPTZ NULL
tags JSONB
created_at TIMESTAMPTZ
updated_at TIMESTAMPTZ
```

`capacity_snapshot` may contain:

```json
{
  "available_cpu": 24,
  "available_memory_mb": 65536,
  "available_vram_mb": 16000,
  "queue_depth": 12,
  "healthy_workers": 8,
  "running_attempts": 20
}
```

---

### workers

Represents durable worker identity and important status transitions.

```text
id UUID PK
cluster_id UUID FK → clusters.id
name TEXT
status TEXT           -- REGISTERED, HEALTHY, SUSPECT, UNHEALTHY, DRAINING, OFFLINE
total_cpu INTEGER
total_memory_mb INTEGER
total_vram_mb INTEGER NULL
tags JSONB
last_seen_at TIMESTAMPTZ NULL
last_status_change_at TIMESTAMPTZ NULL
drain_requested BOOLEAN DEFAULT FALSE
created_at TIMESTAMPTZ
updated_at TIMESTAMPTZ
```

Do not store every heartbeat here.

---

### resource_allocations

Represents reserved resources for one attempt.

```text
id UUID PK
job_attempt_id UUID FK → job_attempts.id
cpu_reserved INTEGER
memory_mb_reserved INTEGER
vram_mb_reserved INTEGER NULL
active BOOLEAN
created_at TIMESTAMPTZ
released_at TIMESTAMPTZ NULL
```

Do not duplicate `job_id`, `cluster_id`, `worker_id`, or `user_id` here. They are inferred through `job_attempts` and related tables.

---

### job_events

Represents a durable user/system timeline for job detail pages.

```text
id UUID PK
job_id UUID FK → jobs.id
job_attempt_id UUID NULL FK → job_attempts.id
event_type TEXT
payload JSONB
created_at TIMESTAMPTZ
```

Use for timeline events, not raw log lines.

Examples:

```text
job.queued
job.routed
attempt.assigned
attempt.started
attempt.lost
job.retrying
job.dead_lettered
```

---

### outbox_events

Represents events/commands waiting to be published to Solace.

```text
id UUID PK
aggregate_type TEXT       -- job, attempt, worker, cluster
aggregate_id UUID
event_type TEXT
topic TEXT
payload JSONB
status TEXT               -- PENDING, PUBLISHED, FAILED, DEAD_LETTER
publish_attempts INTEGER DEFAULT 0
available_at TIMESTAMPTZ
published_at TIMESTAMPTZ NULL
last_error TEXT NULL
created_at TIMESTAMPTZ
```

---

## 12. Status Enums

### JobStatus

```text
CREATED
QUEUED
ROUTED
SCHEDULED
STARTING
RUNNING
SUCCEEDED
FAILED
RETRYING
CANCEL_REQUESTED
CANCELLED
TIMED_OUT
DEAD_LETTER
```

### AttemptStatus

```text
CREATED
ROUTED_TO_CLUSTER
ASSIGNED
STARTING
RUNNING
SUCCEEDED
FAILED
TIMED_OUT
CANCELLED
LOST
```

### ClusterStatus

```text
HEALTHY
UNHEALTHY
DRAINING
OFFLINE
```

### WorkerStatus

```text
REGISTERED
HEALTHY
SUSPECT
UNHEALTHY
DRAINING
OFFLINE
```

### RegionMode

```text
ANY
PREFER
REQUIRE
```

### OutboxStatus

```text
PENDING
PUBLISHED
FAILED
DEAD_LETTER
```

---

## 13. Important Constraints and Invariants

```text
A job can have many attempts.
A job has zero or one current attempt.
`jobs.current_attempt_id`, if present, must point to an attempt whose `job_id` is the same job.
A job should have at most one active attempt.
Each attempt number should be unique per job.
An attempt can be routed to a cluster before it has a worker.
A worker assignment must be protected by a fencing token.
A stale worker completion must not overwrite newer state.
Active resource allocations must not exceed worker capacity.
Recovery must check lease expiry before marking an attempt LOST.
Workers do not own durable truth; the Regional Cluster Manager persists worker events.
```

Suggested indexes/constraints:

```sql
CREATE UNIQUE INDEX unique_attempt_number_per_job
ON job_attempts(job_id, attempt_number);

CREATE UNIQUE INDEX one_active_attempt_per_job
ON job_attempts(job_id)
WHERE status IN ('ROUTED_TO_CLUSTER', 'ASSIGNED', 'STARTING', 'RUNNING');

CREATE UNIQUE INDEX unique_worker_name_per_cluster
ON workers(cluster_id, name);

CREATE UNIQUE INDEX one_active_allocation_per_attempt
ON resource_allocations(job_attempt_id)
WHERE active = TRUE;
```

---

## 14. Suggested Indexes

```text
jobs(status, queued_at)
jobs(status, retry_count)
jobs(current_attempt_id)

job_attempts(job_id, attempt_number)
job_attempts(worker_id, status)
job_attempts(cluster_id, status)
job_attempts(lease_expires_at)

workers(cluster_id, status)
workers(cluster_id, last_seen_at)

resource_allocations(job_attempt_id)
resource_allocations(job_attempt_id) WHERE active = TRUE

job_events(job_id, created_at)

outbox_events(status, available_at)
```

---

## 15. Maven Repository Structure

Use a Maven multi-module monorepo.

```text
PulseGrid/
  README.md
  IMPLEMENTATION.md
  docker-compose.yml
  .env.example
  pom.xml

  backend/
    pom.xml

    common/
      pom.xml
      src/main/java/com/pulsegrid/common/
        domain/
        messaging/
        events/
        ids/

    control-plane/
      pom.xml
      src/main/java/com/pulsegrid/controlplane/
        PulseGridControlPlaneApplication.java
        api/
        config/
        db/
        jobs/
        outbox/
        scheduler/global/
        cluster/regional/
        cluster/registry/
        cluster/resource/
        cluster/recovery/
        realtime/
        projection/
        messaging/

    worker-agent/
      pom.xml
      src/main/java/com/pulsegrid/worker/
        PulseGridWorkerAgentApplication.java
        heartbeat/
        commands/
        docker/
        logs/
        events/

  frontend/
    package.json
    vite.config.ts
    index.html
    src/

  db/
    migrations/

  examples/
    jobs/

  docs/
    architecture.md
    database-schema.md
    event-topics.md
    scheduling-policies.md
    failure-modes.md
    scaling-notes.md
```

---

## 16. Java Backend Module Choices

### common

Shared types only.

```text
JobStatus
AttemptStatus
WorkerStatus
ClusterStatus
RegionMode
OutboxStatus
EventEnvelope
TopicNames
QueueNames
```

Do not put service logic here.

### control-plane

Contains the modular control-plane implementation:

```text
API module
Outbox Publisher module
Global Scheduler module
Regional Cluster Manager module
Recovery module
UI Projection module
Realtime Gateway module
```

These may run in one Spring Boot app initially.

### worker-agent

Runs on logical worker nodes:

```text
heartbeats
worker command consumer
Docker runner
log file writer
lifecycle event publisher
```

---

## 17. Technology Details

### Java/Spring Boot

Use Java 21 and Spring Boot.

Recommended dependencies:

```text
spring-boot-starter-web
spring-boot-starter-websocket
spring-boot-starter-jdbc
spring-boot-starter-actuator
spring-boot-starter-validation
spring-boot-starter-security later
spring-jms
postgresql driver
flyway-core
micrometer-registry-prometheus
solace-jms dependency
docker-java for worker-agent
```

### Persistence access

Use JDBC or jOOQ for scheduler/outbox/recovery paths because you need explicit SQL and locking behavior.

JPA is optional for simple CRUD, but using JDBC/jOOQ everywhere keeps the system predictable.

### Messaging

Use JMS with Solace.

For the first version, prefer simple durable queues for commands/lifecycle events and non-persistent topic messages for heartbeats. If Solace-specific features are needed later, isolate them inside the messaging module without changing the domain code.

Pattern:

```text
@JmsListener for durable queues
JmsTemplate for publishing
message headers for event_id, correlation_id, command_id
JSON payloads for event bodies
```

### Frontend

Use:

```text
React
Vite
TypeScript
TanStack Query
WebSocket client
```

Vite is preferred over Next.js because PulseGrid is an internal dashboard, not an SEO/SSR-heavy public application.

### Optional ML service later

If ML is added later, make it a separate Python service.

It should not import Java code. It should communicate through:

```text
Solace events
REST API
gRPC later if needed
PostgreSQL read models
```

Possible ML service responsibilities:

```text
consume attempt completed events
train/update runtime/failure models
expose prediction endpoint
write prediction results later
```

Scheduler fallback if ML is unavailable:

```text
use estimated_runtime_seconds
else default estimate
```

---

## 18. Local Docker Compose Services

Initial compose services:

```text
postgres
solace
control-plane
worker-eu-a
worker-eu-b
worker-eu-c
worker-am-a
worker-am-b
frontend
```

Optional later:

```text
nginx
prometheus
grafana
ml-service
```

Workers can be configured with environment variables:

```text
WORKER_ID=worker-eu-a
CLUSTER_REGION=eu
WORKER_CPU=2
WORKER_MEMORY_MB=2048
WORKER_TAGS=tier=small,region=eu
```

---

## 19. Updated Implementation Order

Do not start with the full distributed version. Build the smallest useful control-plane plus worker-agent loop first, then add recovery and UI depth.

### Milestone 1: Java foundation

```text
Create Maven multi-module project.
Create Spring Boot control-plane app.
Create Spring Boot worker-agent app.
Add PostgreSQL and Flyway.
Add Solace container.
Add /health endpoint through Spring Actuator.
```

### Milestone 2: Schema, seed data, and job submission

```text
Create database migrations for the core schema.
Seed at least two clusters: eu and am.
Seed or register worker rows for local development.
Implement POST /jobs.
Write job_submissions + jobs.
Write outbox event job.queued.
Implement outbox publisher to Solace.
```

### Milestone 3: Worker heartbeat and registry basics

```text
Worker agents emit heartbeat messages.
Regional Cluster Manager consumes heartbeats.
Build in-memory Worker Registry.
Persist only meaningful worker transitions, not every heartbeat.
Show basic worker/cluster state through the API.
```

### Milestone 4: Global scheduling

```text
Create global scheduler queue.
Consume job.queued.
Read queued jobs.
Read cluster summaries.
Select target cluster.
Create job_attempt with cluster_id.
Set jobs.current_attempt_id.
Write outbox command to the selected regional cluster queue.
```

### Milestone 5: Regional placement and worker command dispatch

```text
Create regional cluster queue.
Implement Regional Cluster Manager placement flow.
Use first-fit or least-loaded placement.
Assign attempt to worker.
Create resource allocation.
Set fencing token and assignment generation.
Write worker run command outbox event.
```

### Milestone 6: Worker execution and lifecycle persistence

```text
Worker consumes its queue.
Worker starts Docker container.
Worker writes stdout/stderr to local files.
Worker emits attempt started/completed/failed events.
Regional Cluster Manager validates fencing token/generation.
Regional Cluster Manager persists lifecycle events and final job state.
```

### Milestone 7: Recovery

```text
Detect heartbeat timeout.
Mark worker unhealthy/offline.
Check active attempts.
Use lease expiry to mark attempts LOST.
Release resource allocation.
Retry locally or return to global queue.
Dead-letter after retry exhaustion.
Add periodic sweep for expired leases/stuck attempts.
```

### Milestone 8: Dashboard

```text
React/Vite dashboard.
Submit job form.
Jobs table.
Job detail page.
Worker/cluster page.
WebSocket live updates.
Basic event timeline from job_events.
```

### Milestone 9: Additional scheduling policies

```text
Priority selection.
SJF selection.
Deadline-aware selection.
Best-fit placement.
Least-loaded placement.
Backfilling later.
```

### Milestone 10: Observability and polish

```text
Spring Actuator.
Prometheus metrics.
README and diagrams.
Failure simulation buttons.
Architecture docs.
```

---

## 20. Final Interview Narrative

The final project should support this explanation:

```text
I built PulseGrid, an event-driven distributed job scheduler for containerized research workloads. Users submit Docker image-plus-command jobs with resource requests, priorities, retry limits, deadlines, and optional region preferences. A Java/Spring Boot control plane stores durable state in PostgreSQL and publishes commands/events through Solace PubSub+ using the transactional outbox pattern. The Global Scheduler selects jobs and routes them to regional clusters. Each Regional Cluster Manager keeps an in-memory worker registry from heartbeat events, chooses the best local worker, reserves resources, and emits worker commands. Worker agents run real Docker containers, write logs to local files, and emit lifecycle events. Recovery uses heartbeat timeouts, leases, fencing tokens, retries, and dead-lettering to handle worker failures safely. The React/Vite dashboard receives live updates through WebSockets while PostgreSQL remains the source of truth.
```
