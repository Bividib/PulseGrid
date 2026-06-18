# PulseGrid Canonical Implementation Handoff

## 0. Purpose

This document is the canonical implementation handoff for **PulseGrid**. It replaces the earlier Python/FastAPI + Redis Streams plan, the previous updated architecture handoff, and the separate scheduler supplement. Future agents should treat this file as the single source of implementation direction.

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
- Add a domain-level job admission layer before durable job creation.
- Keep global job selection, global cluster selection, and local worker placement behind separate policy interfaces.
- Keep worker command consumers independent from Docker through a `JobExecutor` interface.
- Store logs and artifacts on the worker filesystem initially through an `ArtifactStore` abstraction.
- Treat capacity snapshots as expiring data and never route using stale snapshots.
- Implement cancellation, retry backoff, and application-level dead-lettering only after the core route/place/execute/lifecycle pipeline exists.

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
next_retry_at TIMESTAMPTZ NULL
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
artifact_dir TEXT NULL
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
jobs(status, next_retry_at) WHERE status = 'RETRYING'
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
        admission/
        config/
        db/
        jobs/
        outbox/
        scheduler/global/
        scheduler/policy/
        cluster/regional/
        cluster/registry/
        cluster/resource/
        cluster/placement/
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
        executor/
        artifacts/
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

## 18. Required Refinements A-H

The following refinements are part of the canonical design. Some establish interfaces immediately; others become active only after their dependencies exist. Do not implement complex behavior against placeholder scheduler, placement, execution, or lifecycle services.

Dependency classification:

| Refinement | Add structure | Activate behavior |
| --- | --- | --- |
| A. Job admission | During submission milestone | Immediately |
| F. Scheduler policy interfaces | Before scheduler implementation | With global/local scheduling |
| G. Worker executor abstraction | Before worker execution | With Docker execution |
| H. Log/artifact store | Before worker execution | With Docker execution |
| E. Capacity snapshot TTL | Add configuration/predicate early | After capacity reporting exists |
| B. Cancellation | Define typed contracts early | After assignment and lifecycle persistence |
| C. Retry backoff | Add policy/schema with recovery | After attempt failures can be persisted |
| D. Dead-letter state | Enum/schema already present | With retry exhaustion and recovery |

### A. Job Admission Controller

#### Goal

Add a domain validation layer between the REST request and durable job creation. The system must reject malformed or permanently unschedulable submissions before inserting `job_submissions`, `jobs`, or outbox rows.

This is a domain service, not an HTTP controller.

```text
control-plane/
  admission/
    JobAdmissionController.java
    JobAdmissionPolicy.java
    JobAdmissionResult.java
    AdmissionViolation.java
    InvalidJobSubmissionException.java
```

#### Flow

```text
REST API receives submission
        |
Bean Validation checks structural request constraints
        |
JobAdmissionController evaluates domain policies
        |
valid:
  create job_submission
  create job
  create job.queued outbox event

invalid:
  throw InvalidJobSubmissionException
  return structured HTTP 400 response
```

#### Validation ownership

Use Jakarta Bean Validation for request-local structural rules:

- image is present and not blank
- command is present and not blank
- requested CPU is greater than zero
- requested memory is greater than zero
- timeout is greater than zero
- max retries is non-negative
- timeout and retry counts remain within configurable safety maxima
- region mode is present and one of `ANY`, `PREFER`, `REQUIRE`
- priority is within the chosen supported range

Use admission policies for database/configuration-dependent rules:

- if `region_mode = REQUIRE`, `preferred_region` must be present
- if `preferred_region` is present, the region must match a known cluster
- requested CPU/RAM/VRAM must not exceed every cluster allowed by the region policy
- optional image allow/deny policy later
- optional user quota policy later

Admission capacity checks use **configured total cluster capacity**, not current free capacity. A temporarily busy cluster must leave a valid job queued rather than permanently reject it.

#### Interfaces

```java
public interface JobAdmissionPolicy {
    List<AdmissionViolation> evaluate(JobSubmissionRequest request);
}

public record AdmissionViolation(
    String field,
    String code,
    String message
) {}

public record JobAdmissionResult(
    boolean accepted,
    List<AdmissionViolation> violations
) {}
```

`JobAdmissionController` executes all policies and aggregates violations. Do not use a single boolean validator because the API needs field-level diagnostics and policies should remain independently testable.

#### API response

Invalid admission returns `400 Bad Request`:

```json
{
  "error": "INVALID_JOB_SUBMISSION",
  "message": "Job submission failed admission checks.",
  "fields": {
    "requestedMemoryMb": "Requested memory exceeds every eligible cluster.",
    "preferredRegion": "Unknown cluster region."
  }
}
```

Implement this using `InvalidJobSubmissionException` and `@RestControllerAdvice`. Do not throw an unhandled `IllegalArgumentException`, which would incorrectly produce a server error.

#### Persistence

No new table is required. Rejected submissions are not persisted initially. Audit storage for rejected submissions is a future extension.

#### Scheduled submission correction

Admission must preserve one-shot scheduling behavior:

- `scheduled_for` null or due now: create job as `QUEUED`, set `queued_at`, emit `job.queued`
- `scheduled_for` in the future: create job as `CREATED`, leave `queued_at` null, do not emit `job.queued` until the scheduler activates it

### B. Cancellation Flow

#### Goal

Support durable, event-driven, idempotent user cancellation for queued, routed, assigned, starting, running, and retrying jobs.

#### API

```http
POST /api/jobs/{jobId}/cancel
```

Allowed source states:

```text
QUEUED
ROUTED
SCHEDULED
STARTING
RUNNING
RETRYING
```

Terminal states:

```text
SUCCEEDED
FAILED
CANCELLED
TIMED_OUT
DEAD_LETTER
```

Repeated cancellation of `CANCEL_REQUESTED` or `CANCELLED` is idempotent. Requests against other terminal states return a stable conflict or no-op response; choose one API convention and document it.

#### Dependencies

Define typed cancellation contracts early, but do not activate distributed cancellation until all of these exist:

- attempts can be routed and assigned
- worker run commands are typed
- workers retain active `ExecutionHandle` values by attempt ID
- lifecycle events are consumed and persisted
- fencing token and assignment generation are validated
- attempt state transitions are centralized

Queued jobs with no active attempt may be cancelled as soon as the API/state-transition layer exists.

#### Distributed flow

```text
User requests cancellation
        |
JobCancellationService locks job/current attempt
        |
queued without active attempt:
  mark job CANCELLED
  write job.cancelled event/outbox update

active attempt:
  mark job CANCEL_REQUESTED
  write job.cancel_requested event
  write cluster cancel command to outbox
        |
Outbox Publisher -> Solace regional cluster queue
        |
Regional Cluster Manager validates current attempt
        |
publish worker cancel command
        |
Worker validates attempt ID, worker ID, fencing token,
assignment generation, and active execution handle
        |
JobExecutor.cancel(handle)
        |
Worker publishes attempt.cancelled
        |
Regional Cluster Manager validates event and commits
attempt CANCELLED + job CANCELLED + allocation release
```

#### Messaging

Cluster destination:

```text
q.pulsegrid.cluster.{region}
pulsegrid.command.cluster.cancel-attempt.v1
```

Worker destination:

```text
q.pulsegrid.worker.{region}.{workerId}
pulsegrid.command.worker.cancel-attempt.v1
```

Add typed common-module contracts:

```text
CancelClusterAttemptCommand
CancelWorkerAttemptCommand
AttemptCancelledEvent
```

Each must include:

- command/event ID
- job ID
- attempt ID
- region
- worker ID when known
- assignment generation
- fencing token
- occurred/issued timestamp
- cancellation reason where appropriate

#### Worker behavior

Maintain:

```text
attempt_id -> ExecutionHandle
```

On cancel:

1. Deserialize and validate command.
2. Ignore if attempt is already terminal or handle is absent because it completed.
3. Reject stale fencing token/generation.
4. Request graceful stop.
5. Kill after configured grace period if still running.
6. Publish `attempt.cancelled` with exit details if available.
7. Remove active handle.

No new table is required.

### C. Retry Backoff

#### Goal

Prevent rapid retry storms after repeated execution failures, timeouts, lost attempts, or worker loss.

#### Schema

Add through a new Flyway migration:

```sql
ALTER TABLE jobs
ADD COLUMN next_retry_at TIMESTAMPTZ NULL;
```

Do not rewrite an already-applied `V1` migration. Use the next migration version.

`last_retry_at TIMESTAMPTZ` is an optional later diagnostic field and is not required for the beginning implementation.

#### Policy

Create:

```text
cluster/recovery/RetryBackoffPolicy.java
```

Recommended deterministic beginning formula:

```text
delay_seconds = min(300, 5 * 2^(retry_count - 1))
```

This produces:

```text
retry 1: 5 seconds
retry 2: 10 seconds
retry 3: 20 seconds
retry 4: 40 seconds
retry 5: 80 seconds
then capped at 300 seconds
```

If exact staged delays of 5 seconds, 30 seconds, and 2 minutes are preferred, implement them inside the policy. Keep the policy independent and unit-tested either way.

#### Flow

```text
Attempt reaches FAILED, TIMED_OUT, or LOST
        |
Release active resource allocation
        |
If retry_count < max_retries:
  increment retry_count
  jobs.status = RETRYING
  jobs.next_retry_at = now + policy delay
  write job.retrying job_event
  write job.retrying outbox event
        |
Global Scheduler considers job only when due
```

Scheduler eligibility:

```sql
status IN ('QUEUED', 'RETRYING')
AND (next_retry_at IS NULL OR next_retry_at <= now())
```

Use PostgreSQL state and the existing scheduler/outbox path. Do not add a separate retry queue initially.

Retry routing:

- retry locally if only the worker failed and the cluster remains healthy
- return to global scheduler if the cluster is unhealthy or placement repeatedly fails
- never escape a required region
- dead-letter when retry budget is exhausted

### D. Application-Level Dead-Letter State

#### Goal

Represent terminal job failure explicitly and separately from broker-level dead-letter messages.

A job becomes `DEAD_LETTER` when:

- the latest attempt is `FAILED`, `TIMED_OUT`, or `LOST`
- retry budget has been exhausted
- no further automated execution should occur

#### Transactional terminal flow

```text
Attempt becomes terminal
        |
Lock job, attempt, and active allocation
        |
Mark attempt terminal
Release allocation
        |
retry_count < max_retries:
  schedule retry using RetryBackoffPolicy

otherwise:
  jobs.status = DEAD_LETTER
  jobs.finished_at = now
  jobs.next_retry_at = null
  jobs.last_error = final failure reason
  write job.dead_lettered job_event
  write job.dead_lettered outbox event
```

Use existing:

- `JobStatus.DEAD_LETTER`
- `jobs.last_error`
- `jobs.finished_at`
- terminal attempt statuses
- `job_events`
- `outbox_events`

No additional dead-letter table is required.

Broker-level DLQ handling is separate. Keep `q.pulsegrid.dlq` documented, but do not build broker redelivery administration unless Solace configuration makes it straightforward after the core lifecycle works.

Dashboard presentation:

```text
Status: Dead Letter
Final error: <jobs.last_error>
Attempts: <retry_count> / <max_retries>
```

### E. Capacity Snapshot TTL

#### Goal

Prevent global routing to stale, dead, or disconnected regional clusters.

Use existing cluster fields:

```text
capacity_snapshot JSONB
last_capacity_report_at TIMESTAMPTZ
status
```

#### Configuration

```yaml
pulsegrid:
  scheduler:
    cluster-capacity-ttl-seconds: 30
  cluster:
    capacity-report-interval-ms: 5000
```

Add a reusable `CapacitySnapshotFreshnessPolicy` or equivalent predicate early. Enable strict routing enforcement only after the Regional Cluster Manager publishes/persists snapshots; otherwise seeded clusters with no reports would all become immediately ineligible.

#### Snapshot content

At minimum:

```json
{
  "available_cpu": 4,
  "available_memory_mb": 8192,
  "available_vram_mb": null,
  "healthy_workers": 3,
  "running_attempts": 2,
  "queue_depth": 0
}
```

Regional Cluster Manager responsibilities:

1. Read fresh worker snapshots from the in-memory registry.
2. Exclude stale, unhealthy, and draining workers.
3. Subtract durable active allocations where needed.
4. Calculate aggregate available resources and queue depth.
5. Persist `capacity_snapshot` and `last_capacity_report_at`.
6. Publish `pulsegrid/cluster/{region}/capacity-snapshot/v1`.

#### Global scheduler eligibility

A cluster is eligible only if:

```text
status = HEALTHY
not draining
last_capacity_report_at is present
now - last_capacity_report_at <= configured TTL
snapshot has enough requested CPU/RAM/VRAM
region and capability requirements are satisfied
```

If all clusters are stale or unavailable:

- leave job `QUEUED` or `RETRYING`
- do not create an attempt
- log/metric `scheduler.no_eligible_cluster`
- optionally publish a non-durable diagnostic event

Do not create repeated `job_events` on every scheduler tick for the same lack of capacity.

### F. Scheduler Policy Interfaces

#### Goal

Separate scheduling mechanism from policy. PulseGrid has three distinct decisions and must not collapse them into one interface:

1. Which queued job is considered next?
2. Which regional cluster receives it?
3. Which worker inside that cluster executes it?

#### Interfaces

```java
public interface GlobalJobSelectionPolicy {
    Optional<JobView> chooseJob(List<JobView> eligibleJobs);
}

public interface GlobalClusterSelectionPolicy {
    Optional<ClusterChoice> chooseCluster(
        JobView job,
        List<ClusterSnapshot> candidateClusters
    );
}

public interface LocalPlacementPolicy {
    Optional<WorkerChoice> chooseWorker(
        JobAttemptView attempt,
        List<WorkerSnapshot> candidateWorkers
    );
}
```

Initial implementations:

```text
FifoJobSelectionPolicy
BestFitClusterPolicy
LeastLoadedWorkerPolicy
```

Global job selection initially considers:

- job status and retry due time
- queued time
- priority later
- estimated runtime later
- deadline later

Global cluster selection considers:

- `ANY`, `PREFER`, `REQUIRE` region mode
- cluster health and drain state
- capacity snapshot freshness
- requested CPU/RAM/VRAM
- required tags/capabilities
- preferred-region bonus
- queue depth

Local placement considers:

- worker heartbeat freshness and health
- drain state
- available CPU/RAM/VRAM
- durable active allocations
- worker tags/capabilities
- resulting worker load

Mechanism remains responsible for:

- row locking
- rechecking state within the transaction
- attempt creation
- assignment generation and fencing token
- allocation creation
- state transitions
- outbox creation

Policies only select/rank; they do not perform persistence.

Do not implement yet:

- ML scheduling
- quota/fair-share
- gang scheduling
- multi-tenant weighted policy
- complex backfilling

Add new policies only after FIFO/best-fit/least-loaded complete the full execution lifecycle.

### G. Worker Executor Abstraction

#### Goal

Prevent the JMS command consumer from hardcoding Docker-specific execution.

```text
worker-agent/
  executor/
    JobExecutor.java
    ExecutionHandle.java
    ExecutionStatus.java
    DockerJobExecutor.java
```

Suggested interface:

```java
public interface JobExecutor {
    ExecutionHandle start(RunAttemptCommand command);
    void cancel(ExecutionHandle handle);
    ExecutionStatus inspect(ExecutionHandle handle);
}
```

Use typed message contracts instead of passing raw JSON strings into the runner:

```text
RunAttemptCommand
CancelAttemptCommand
AttemptStartedEvent
AttemptCompletedEvent
AttemptFailedEvent
AttemptCancelledEvent
```

Each command/event carries:

- command/event ID
- correlation ID
- job ID
- attempt ID
- attempt number
- worker ID
- region
- assignment generation
- fencing token
- image and command where required
- CPU/RAM/VRAM requests
- timeout
- timestamp

#### DockerJobExecutor responsibilities

- pull image if missing
- create container
- set command and environment
- apply basic CPU/RAM constraints where supported
- label container with job, attempt, worker, and fencing metadata
- attach log streams to the artifact store
- start container
- return container ID in `ExecutionHandle`
- inspect running/exited state
- stop gracefully on cancellation/timeout
- kill after grace period when necessary
- remove/retain container according to debug configuration

#### Worker command flow

```text
JMS listener receives worker command
        |
deserialize typed command
        |
validate worker ID and duplicate command ID
        |
validate fencing token / assignment generation against active handle
        |
JobExecutor.start(command)
        |
store attempt ID -> ExecutionHandle
        |
publish attempt.started
        |
monitor execution
        |
publish succeeded, failed, timed-out, or cancelled event
```

Future executors that should remain possible but must not be implemented now:

- `PodmanJobExecutor`
- `KubernetesJobExecutor`
- `LocalProcessExecutor`

### H. Log And Artifact Store

#### Goal

Treat stdout, stderr, metadata, and job outputs as first-class runtime files without storing raw logs in PostgreSQL.

```text
worker-agent/
  artifacts/
    ArtifactStore.java
    LocalArtifactStore.java
    AttemptArtifactPaths.java
```

Configuration:

```yaml
pulsegrid:
  worker:
    artifact-root: ./data/artifacts
```

Filesystem layout:

```text
data/
  artifacts/
    jobs/
      {jobId}/
        attempts/
          {attemptId}/
            stdout.log
            stderr.log
            metadata.json
            outputs/
```

Database fields:

```text
job_attempts.stdout_path
job_attempts.stderr_path
job_attempts.artifact_dir
```

`stdout_path` and `stderr_path` already belong in the initial schema. Add `artifact_dir` through the next Flyway migration if it is absent.

#### ArtifactStore responsibilities

- create attempt directory safely
- prevent `..` and absolute path traversal
- open stdout/stderr sinks
- expose output directory
- atomically write/update metadata where practical
- finalize metadata on terminal execution state

`metadata.json` should include:

- job ID
- attempt ID
- worker ID
- container ID
- image
- command
- start/end timestamps
- exit code
- terminal status
- failure/cancellation reason

#### Worker behavior

1. Create artifact directory before container start.
2. Stream stdout to `stdout.log`.
3. Stream stderr to `stderr.log`.
4. Write initial metadata.
5. Update metadata on start and completion.
6. Include artifact paths in lifecycle events.
7. Regional Cluster Manager persists paths on the attempt after fencing validation.

Control-plane endpoints may be added after execution works:

```http
GET /api/jobs/{jobId}/attempts/{attemptId}/logs/stdout
GET /api/jobs/{jobId}/attempts/{attemptId}/logs/stderr
```

Initial UI may show a stub or bounded tail preview. Avoid loading unbounded logs into memory.

Local filesystem limitations:

- artifacts are lost if the worker filesystem is destroyed
- another control-plane/worker cannot read them without shared storage
- Docker Compose workers should mount a persistent/shared development volume if log retrieval is required

Scaling path:

```text
local files -> shared volume -> MinIO/S3/object storage
```

Do not introduce object storage yet.

### Schema Migration For A-H

The required additive migration is:

```sql
ALTER TABLE jobs
    ADD COLUMN IF NOT EXISTS next_retry_at TIMESTAMPTZ NULL;

ALTER TABLE job_attempts
    ADD COLUMN IF NOT EXISTS artifact_dir TEXT NULL;

CREATE INDEX IF NOT EXISTS jobs_retry_due_idx
    ON jobs(status, next_retry_at)
    WHERE status = 'RETRYING';
```

Confirm these existing fields remain present:

```text
job_attempts.stdout_path
job_attempts.stderr_path
clusters.capacity_snapshot
clusters.last_capacity_report_at
jobs.last_error
jobs.finished_at
```

No new tables are required for A-H.

### New Classes And Contracts

Control plane:

```text
admission/
  JobAdmissionController
  JobAdmissionPolicy
  JobAdmissionResult
  AdmissionViolation
  InvalidJobSubmissionException

scheduler/policy/
  GlobalJobSelectionPolicy
  FifoJobSelectionPolicy
  GlobalClusterSelectionPolicy
  BestFitClusterPolicy

cluster/placement/
  LocalPlacementPolicy
  LeastLoadedWorkerPolicy

cluster/recovery/
  RetryBackoffPolicy

cluster/resource/
  CapacitySnapshotFreshnessPolicy
  CapacityReporter

jobs/
  JobCancellationService
  JobStateTransitionService
```

Worker agent:

```text
executor/
  JobExecutor
  DockerJobExecutor
  ExecutionHandle
  ExecutionStatus

artifacts/
  ArtifactStore
  LocalArtifactStore
  AttemptArtifactPaths
```

Common:

```text
messaging/commands/
  RunAttemptCommand
  CancelClusterAttemptCommand
  CancelWorkerAttemptCommand

events/
  AttemptStartedEvent
  AttemptCompletedEvent
  AttemptFailedEvent
  AttemptCancelledEvent
```

### Explicit Deferrals

Do not add as part of A-H:

- CDC/Debezium outbox
- full microservice deployment split
- Kubernetes executor
- ML scheduler
- object storage
- project/namespace tenancy
- quota/fair-share scheduling
- leader election
- distributed tracing
- benchmark tables
- ML prediction tables
- full broker DLQ administration before core lifecycle completion

---

## 19. Local Docker Compose Services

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

## 20. Canonical Implementation Order

Build one complete vertical slice before adding advanced reliability. Interface preparation may happen earlier, but behavior must only be activated when its dependencies are operational.

### Milestone 0: Development Toolchain

```text
Install/configure JDK 21.
Ensure Maven uses JDK 21 through JAVA_HOME.
Verify java -version and mvn -version agree.
Run mvn test from backend/.
Run frontend npm build/test.
```

Acceptance:

- backend reactor compiles on Java 21
- control-plane and worker-agent application contexts can start
- the repository has a documented development command

### Milestone 1: Foundation And Schema

```text
Confirm Maven multi-module structure.
Confirm Spring Boot control-plane and worker-agent applications.
Start PostgreSQL and Solace through Docker Compose.
Apply Flyway V1 schema and seed data.
Add V2 migration for jobs.next_retry_at and job_attempts.artifact_dir.
Verify Spring Actuator health endpoint.
```

Acceptance:

- clean database can migrate from zero
- seeded EU/AM clusters and workers exist
- no source code depends on manual database setup

### Milestone 2: Admission And Submission

```text
Finish POST /api/jobs request validation.
Implement JobAdmissionController and policies.
Return structured HTTP 400 admission errors.
Handle scheduled_for correctly.
Persist job_submissions and jobs transactionally.
Write job.queued outbox event only for due jobs.
Implement list/detail queries needed by the UI.
```

Acceptance:

- valid immediate job becomes `QUEUED`
- valid future job becomes `CREATED`
- invalid region/resource request returns field-level 400 response
- failed admission creates no submission/job/outbox rows
- submission transaction creates durable state and outbox atomically

### Milestone 3: Outbox And Typed Messaging Contracts

```text
Harden polling OutboxPublisher.
Add publish failure accounting and retry availability.
Define typed run, cancel, and lifecycle contracts in common.
Wrap messages with IDs, correlation IDs, versions, and timestamps.
Define topic/queue mappings centrally.
Configure required Solace queues/subscriptions.
```

Acceptance:

- pending outbox rows publish and become `PUBLISHED`
- broker outage leaves rows retryable
- no scheduler/worker path passes unvalidated raw JSON to domain execution

### Milestone 4: Worker Heartbeats And Identity

```text
Define canonical durable worker identity.
Worker emits heartbeat with worker ID/name, region, capacity, sequence, and observed time.
Regional Cluster Manager consumes heartbeat.
Worker Registry ignores older heartbeat sequences.
Registry marks freshness from received time.
Persist only meaningful worker status transitions.
Expose workers/clusters through REST.
```

Acceptance:

- configured workers appear in the registry
- duplicate/out-of-order heartbeats do not regress state
- stopping a worker eventually makes its registry snapshot stale
- database is not updated for every heartbeat

### Milestone 5: Scheduler Policy Boundaries

```text
Implement GlobalJobSelectionPolicy.
Implement FifoJobSelectionPolicy.
Implement GlobalClusterSelectionPolicy.
Implement BestFitClusterPolicy.
Implement LocalPlacementPolicy.
Implement LeastLoadedWorkerPolicy.
Keep transaction/locking out of policy implementations.
Add unit tests for region modes, freshness, resources, and load.
```

Acceptance:

- policies are deterministic for deterministic input
- `REQUIRE` never falls back regions
- `PREFER` can fall back
- stale/unhealthy/draining candidates are rejected when freshness enforcement is active

### Milestone 6: Global Routing

```text
Activate due CREATED jobs.
Consume job.queued and retain periodic tick safety net.
Lock/select eligible QUEUED/RETRYING jobs.
Use job selection policy.
Read cluster snapshots.
Use cluster selection policy.
Create attempt in ROUTED_TO_CLUSTER state.
Set cluster_id, current_attempt_id, routed_at.
Write job.routed event.
Write cluster place-attempt command to outbox.
```

Acceptance:

- one queued job produces at most one active attempt
- two concurrent scheduler invocations cannot route the same job twice
- no eligible cluster leaves job queued without creating an attempt

### Milestone 7: Regional Placement

```text
Consume typed place-attempt commands.
Load/validate current routed attempt.
Filter workers through ResourceManager.
Select worker through LocalPlacementPolicy.
Lock attempt and relevant durable rows.
Recheck cancellation, cluster ownership, worker health, and capacity.
Create resource allocation.
Assign worker.
Increment assignment_generation.
Generate fencing_token.
Set attempt ASSIGNED and job SCHEDULED.
Write attempt.assigned event.
Write typed worker run command to outbox.
```

Acceptance:

- active allocations never exceed worker capacity
- stale/duplicate placement command is idempotent
- only the current routed attempt can be assigned
- assignment command contains worker identity, generation, and fencing token

### Milestone 8: Executor And Artifact Foundations

```text
Implement JobExecutor interface.
Implement ExecutionHandle and ExecutionStatus.
Implement LocalArtifactStore.
Create safe attempt directory and metadata.
Refactor WorkerCommandConsumer to typed RunAttemptCommand.
Maintain active execution handles by attempt ID.
```

Acceptance:

- executor can be mocked independently of JMS
- artifact path traversal is rejected
- duplicate run command cannot create a second active handle

### Milestone 9: Real Docker Execution And Lifecycle

```text
Implement DockerJobExecutor.
Pull/create/start container.
Apply basic CPU/RAM restrictions.
Stream stdout/stderr to artifact files.
Publish attempt.started.
Inspect execution and enforce timeout.
Publish completed/failed/timed-out lifecycle event.
Regional Cluster Manager validates generation, fencing token, owner, and lease.
Persist attempt/job state and artifact paths.
Release allocation transactionally on terminal state.
```

Acceptance:

- a submitted job completes through API -> outbox -> global -> regional -> worker -> Docker -> lifecycle persistence
- non-zero exit becomes failed attempt
- timeout stops/kills container and persists timeout
- stale lifecycle event cannot overwrite current state

### Milestone 10: Capacity Reporting And TTL

```text
Aggregate fresh worker capacity per cluster every five seconds.
Persist capacity_snapshot and last_capacity_report_at.
Publish cluster capacity event.
Enable strict 30-second TTL in global cluster selection.
Add no-eligible-cluster metric/log.
```

Acceptance:

- stale cluster receives no new routes
- resumed capacity reports make cluster eligible again
- aggregate values reflect worker health, drain state, and active allocations

### Milestone 11: Cancellation

```text
Implement JobCancellationService and API.
Cancel queued jobs directly.
Persist CANCEL_REQUESTED for active attempts.
Publish cluster cancel command through outbox.
Regional manager publishes worker cancel command.
Worker invokes JobExecutor.cancel.
Worker publishes attempt.cancelled.
Regional manager finalizes cancellation and releases allocation.
```

Acceptance:

- duplicate cancel is safe
- cancel during assignment/start/running reaches a terminal consistent state
- stale cancel command cannot kill a newer attempt

### Milestone 12: Recovery, Retry Backoff, And Dead Letter

```text
Detect stale workers from registry.
Persist meaningful unhealthy/offline transitions.
Sweep expired leases and stuck attempts.
Mark expired active attempts LOST.
Release allocations.
Use RetryBackoffPolicy and next_retry_at.
Retry locally or globally according to cluster/region state.
Mark job DEAD_LETTER when retry budget is exhausted.
Write job_events and outbox events transactionally.
```

Acceptance:

- worker loss does not retry before lease expiry
- retry is not eligible before next_retry_at
- required-region job never escapes its region
- retry exhaustion records final error and dead-letter state
- repeated recovery sweeps are idempotent

### Milestone 13: Dashboard And Realtime

```text
Complete React/Vite operational dashboard.
Submit jobs and display admission errors.
Show jobs, attempts, clusters, workers, status, and queue state.
Show artifact/log tail endpoints.
Project backend events into UI-safe messages.
Push WebSocket deltas.
Use REST snapshot after reconnect.
Add cancellation controls.
Show retry due time and dead-letter error.
```

Acceptance:

- browser can submit and observe a full job lifecycle
- reconnect recovers state without relying on missed WebSocket messages
- raw internal secrets/fencing tokens are not exposed to UI

### Milestone 14: Additional Policies

```text
Add priority with starvation aging.
Add shortest-job-first from estimated runtime.
Add deadline/least-slack selection.
Add best-fit and spread local placement.
Store/log enough decision context for explanation.
Keep backfilling, fairness, and ML deferred until baseline benchmarks exist.
```

Acceptance:

- policy switching changes deterministic placement/order tests
- FIFO remains the baseline
- missing runtime estimate has a documented fallback

### Milestone 15: Observability, Failure Simulation, And Documentation

```text
Add Actuator and Prometheus metrics.
Measure queue depth, scheduler decisions, placements, running attempts,
worker freshness, retries, dead letters, outbox lag, and execution duration.
Add safe failure simulation controls.
Complete README and architecture/failure/scaling/event docs.
Document local artifact durability limitation.
Add integration tests for full lifecycle and recovery.
```

Acceptance:

- failure scenarios are reproducible
- metrics explain system behavior
- fresh agent can run the system from documentation

### Later Milestones

Only after the baseline system is complete and benchmarkable:

```text
benchmark harness and policy comparison
fair-share/quota scheduling
backfilling
Python runtime/failure prediction service
adaptive scheduling
object storage
distributed tracing
full microservice extraction
real multi-host deployment
```

---

## 21. Final Interview Narrative

The final project should support this explanation:

```text
I built PulseGrid, an event-driven distributed job scheduler for containerized research workloads. Users submit Docker image-plus-command jobs with resource requests, priorities, retry limits, deadlines, and optional region preferences. A Java/Spring Boot control plane stores durable state in PostgreSQL and publishes commands/events through Solace PubSub+ using the transactional outbox pattern. The Global Scheduler selects jobs and routes them to regional clusters. Each Regional Cluster Manager keeps an in-memory worker registry from heartbeat events, chooses the best local worker, reserves resources, and emits worker commands. Worker agents run real Docker containers, write logs to local files, and emit lifecycle events. Recovery uses heartbeat timeouts, leases, fencing tokens, retries, and dead-lettering to handle worker failures safely. The React/Vite dashboard receives live updates through WebSockets while PostgreSQL remains the source of truth.
```
