# PulseGrid Implementation Supplement: Scheduler Refinements A-H

> **Merged:** This supplement has been fully incorporated into `IMPLEMENTATION.md`, including dependency corrections and the canonical implementation order. Future agents must use `IMPLEMENTATION.md` as the authoritative handoff. This file remains only as the original source record.

This document is a supplementary handoff for the current `IMPLEMENTATION.md`. It summarizes the additional technical refinements that should be added to PulseGrid's beginning implementation without turning the project into a full production-scale system.

The current implementation direction remains:

- Java 21 + Spring Boot
- Maven multi-module project
- Modular control-plane service, not full microservices yet
- Separate worker-agent processes
- PostgreSQL as source of truth
- Solace PubSub+ through JMS
- Transactional outbox with polling publisher
- React + Vite + TypeScript frontend

These changes should be treated as small control-plane improvements, not a major architecture rewrite.

---

## A. Job Admission Controller

### Goal

Add a validation layer between the API request and durable job creation.

The system should not immediately persist every submitted job as schedulable. It should first check whether the job request is valid and schedulable enough to enter the system.

### Where it lives

Inside the control-plane application:

```text
control-plane/
  admission/
    JobAdmissionController.java
    JobAdmissionResult.java
    JobAdmissionPolicy.java
```

This is not an HTTP controller. It is a domain/service component called by the API layer.

### Flow

```text
REST API receives job submission
        ↓
JobAdmissionController validates request
        ↓
If valid:
    create job_submission
    create job
    create outbox event: job.queued
If invalid:
    reject request with validation error
```

### Initial validation rules

Implement only simple checks first:

- `image` is present.
- `command` is present.
- `requested_cpu > 0`.
- `requested_memory_mb > 0`.
- `timeout_seconds > 0`.
- `max_retries >= 0`.
- `region_mode` is one of `ANY`, `PREFER`, `REQUIRE`.
- If `region_mode = REQUIRE`, `preferred_region` must be present.
- If `preferred_region` is present, it should match a known cluster region.
- Requested CPU/RAM should not obviously exceed all known cluster capacity.

### API behavior

If validation fails, return HTTP `400 Bad Request`.

Example response:

```json
{
  "error": "INVALID_JOB_SUBMISSION",
  "message": "Requested memory exceeds available cluster capacity.",
  "fields": {
    "requested_memory_mb": "too_large"
  }
}
```

### Database changes

No new table is required.

Optional later:

- store rejected submissions for audit/debugging.

Do not implement that yet.

---

## B. Cancellation Flow

### Goal

Support user-initiated job cancellation.

A user should be able to cancel a queued, routed, assigned, starting, or running job. Cancellation should be durable, event-driven, and safe if messages are duplicated.

### New API endpoint

```http
POST /api/jobs/{jobId}/cancel
```

### Valid job states for cancellation

Cancellation should be allowed when the job is:

- `QUEUED`
- `ROUTED`
- `SCHEDULED`
- `STARTING`
- `RUNNING`
- `RETRYING`

Cancellation should be rejected or ignored if the job is already terminal:

- `SUCCEEDED`
- `FAILED`
- `CANCELLED`
- `TIMED_OUT`
- `DEAD_LETTER`

### Flow

```text
User clicks Cancel Job
        ↓
API marks job as CANCEL_REQUESTED
        ↓
API writes outbox event
        ↓
Outbox Publisher publishes cancel command
        ↓
Regional Cluster Manager receives cancel command
        ↓
If attempt has assigned worker:
    publish worker cancel command
If attempt is not assigned yet:
    mark attempt/job CANCELLED
        ↓
Worker Agent stops Docker container if running
        ↓
Worker emits attempt.cancelled event
        ↓
Regional Cluster Manager persists final state
```

### Suggested Solace/JMS destinations

Cluster-level cancel command:

```text
q.pulsegrid.cluster.{region}
```

Message type:

```text
pulsegrid.command.cluster.cancel-attempt.v1
```

Worker-level cancel command:

```text
q.pulsegrid.worker.{region}.{workerId}
```

Message type:

```text
pulsegrid.command.worker.cancel-attempt.v1
```

### Database changes

No new table is required.

Use existing fields:

- `jobs.status = CANCEL_REQUESTED`
- `job_attempts.status = CANCELLED`
- `jobs.status = CANCELLED`
- `job_events.event_type = job.cancel_requested`
- `job_events.event_type = attempt.cancelled`
- `outbox_events` for cancel commands and UI updates

### Worker behavior

The Worker Agent should maintain a map of active containers:

```text
attempt_id -> container_id
```

On cancel command:

1. Validate `attempt_id`, `fencing_token`, and `assignment_generation`.
2. Stop/kill the Docker container.
3. Emit `attempt.cancelled`.
4. Include exit details if available.

### Idempotency rule

Cancellation must be safe to repeat.

If an attempt is already terminal, ignore duplicate cancel commands.

---

## C. Retry Backoff

### Goal

Avoid retry storms when jobs repeatedly fail or workers disappear.

The current design has `retry_count` and `max_retries`. Add a simple retry delay so failed jobs are not retried immediately in a tight loop.

### Database change

Add to `jobs`:

```text
next_retry_at TIMESTAMPTZ NULL
```

Optional later:

```text
last_retry_at TIMESTAMPTZ NULL
```

Not required for the beginning implementation.

### Retry policy

Start with a fixed or simple exponential backoff.

Recommended beginning policy:

```text
retry_count = 1 -> retry after 5 seconds
retry_count = 2 -> retry after 30 seconds
retry_count >= 3 -> retry after 2 minutes
```

Or use:

```text
delay_seconds = min(300, 5 * 2^(retry_count - 1))
```

### Flow

```text
Attempt fails or is marked LOST
        ↓
Recovery Service checks retry_count < max_retries
        ↓
Increment retry_count
Set jobs.status = RETRYING
Set jobs.next_retry_at = now + backoff
Write outbox/UI event
        ↓
Scheduler only picks job again once next_retry_at <= now
```

### Scheduler query rule

When selecting jobs, the Global Scheduler should only consider jobs where:

```sql
status IN ('QUEUED', 'RETRYING')
AND (next_retry_at IS NULL OR next_retry_at <= now())
```

### Beginning implementation note

Do not add a separate retry queue yet.

Use PostgreSQL state and the existing global scheduler queue/outbox path.

---

## D. Dead-Letter State

### Goal

Make failed terminal jobs explicit.

There are two different dead-letter concepts:

1. Application-level dead-lettered jobs.
2. Broker-level dead-lettered messages.

This task only requires the application-level state.

### Application-level dead-letter

A job becomes `DEAD_LETTER` when:

- retry count has reached `max_retries`, and
- the latest attempt failed, timed out, or was lost, and
- the system should not retry it again.

### Flow

```text
Attempt fails / times out / is lost
        ↓
Recovery Service or RCM checks retry_count
        ↓
If retry_count >= max_retries:
    jobs.status = DEAD_LETTER
    jobs.finished_at = now
    jobs.last_error = final failure reason
    current attempt remains terminal
    resource allocation is released
    job_events row is written
    outbox event is written for UI/realtime
```

### Database usage

Use existing tables:

- `jobs.status = DEAD_LETTER`
- `jobs.last_error`
- `jobs.finished_at`
- `job_attempts.status = FAILED`, `TIMED_OUT`, or `LOST`
- `job_events.event_type = job.dead_lettered`
- `outbox_events.event_type = job.dead_lettered`

### Broker DLQ

Do not implement broker-level DLQ handling yet unless Solace/JMS configuration already provides it easily.

It can be documented as future hardening.

### UI behavior

The job queue/detail view should show:

```text
Status: Dead Letter
Final error: <jobs.last_error>
Attempts: <retry_count> / <max_retries>
```

---

## E. Capacity Snapshot TTL

### Goal

Prevent the Global Scheduler from routing jobs to stale or dead clusters.

The Global Scheduler uses cluster capacity snapshots reported by each Regional Cluster Manager. Those snapshots must have a freshness check.

### Existing table

Use existing fields in `clusters`:

```text
capacity_snapshot JSONB NULL
last_capacity_report_at TIMESTAMPTZ NULL
status TEXT
```

### Add config

Add a configurable value:

```text
pulsegrid.scheduler.cluster-capacity-ttl-seconds=30
```

Example beginning default:

```text
30 seconds
```

### Global Scheduler rule

A cluster is eligible only if:

```text
cluster.status = HEALTHY
AND cluster.last_capacity_report_at IS NOT NULL
AND now - cluster.last_capacity_report_at <= capacity_ttl
AND capacity_snapshot indicates enough available CPU/RAM
```

If a cluster has stale capacity:

```text
treat it as temporarily unavailable
do not route new jobs to it
```

### Regional Cluster Manager behavior

RCM should periodically publish/persist capacity snapshots.

Beginning interval:

```text
every 5 seconds
```

Snapshot should include at least:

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

### Failure behavior

If all clusters are stale/unavailable:

```text
leave job QUEUED or RETRYING
do not create a new attempt
emit/log scheduler.no_eligible_cluster
```

A `job_events` row is optional for this case. Logging is enough for the beginning.

---

## F. Scheduler Policy Interfaces

### Goal

Separate scheduling policy from scheduling mechanism.

The scheduler should not hardcode all placement logic directly in one class. Keep policies replaceable so future strategies can be added without rewriting the scheduler.

### Global policy

Add an interface:

```java
public interface GlobalSchedulingPolicy {
    Optional<ClusterChoice> chooseCluster(
        JobView job,
        List<ClusterSnapshot> candidateClusters
    );
}
```

Initial implementation:

```java
public final class BestFitClusterPolicy implements GlobalSchedulingPolicy {
    // Choose a healthy, fresh cluster with enough resources.
    // Prefer requested region depending on region_mode.
}
```

### Local placement policy

Add an interface:

```java
public interface LocalPlacementPolicy {
    Optional<WorkerChoice> chooseWorker(
        JobAttemptView attempt,
        List<WorkerSnapshot> candidateWorkers
    );
}
```

Initial implementation:

```java
public final class LeastLoadedWorkerPolicy implements LocalPlacementPolicy {
    // Choose a healthy worker with enough available CPU/RAM.
}
```

### Policy rules for beginning implementation

Global policy should account for:

- region mode: `ANY`, `PREFER`, `REQUIRE`
- cluster health
- capacity snapshot freshness
- requested CPU/RAM
- queue depth if available

Local policy should account for:

- worker health
- available CPU/RAM from Worker Registry
- active resource allocations
- drain state

### Do not implement yet

Do not implement:

- ML scheduling
- fairness
- quota
- backfilling
- gang scheduling
- multi-tenant weighted policies

Just keep the interface boundaries ready.

---

## G. Worker Executor Abstraction

### Goal

Avoid hardcoding Docker execution directly into the worker command listener.

The Worker Agent should have an executor interface so Docker is the first backend, not the only possible backend forever.

### Where it lives

Inside `worker-agent`:

```text
worker-agent/
  executor/
    JobExecutor.java
    ExecutionHandle.java
    DockerJobExecutor.java
```

### Interface

Example shape:

```java
public interface JobExecutor {
    ExecutionHandle start(RunAttemptCommand command);
    void cancel(ExecutionHandle handle);
    ExecutionStatus inspect(ExecutionHandle handle);
}
```

### Docker implementation

Beginning implementation:

```text
DockerJobExecutor
```

Responsibilities:

- pull image if necessary
- create container
- set command
- set environment variables
- apply basic CPU/RAM constraints if possible
- start container
- write stdout/stderr to the local log/artifact store
- return container ID as part of `ExecutionHandle`
- stop/kill container on cancel or timeout

### Worker Agent flow

```text
Worker command consumer
        ↓
validate fencing token / assignment generation
        ↓
JobExecutor.start(...)
        ↓
emit attempt.started
        ↓
wait/monitor process
        ↓
emit attempt.succeeded or attempt.failed
```

### Future executors

Do not implement these now, but the abstraction should make them possible:

- `PodmanJobExecutor`
- `KubernetesJobExecutor`
- `LocalProcessExecutor`

---

## H. Log / Artifact Store

### Goal

Treat logs and job output artifacts as first-class runtime files without storing full logs in PostgreSQL.

For the beginning implementation, use local filesystem storage. Do not introduce S3, MinIO, or a log aggregation stack yet.

### Local layout

Use a configurable root path:

```text
pulsegrid.worker.artifact-root=./data/artifacts
```

Recommended layout:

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

Example:

```text
data/artifacts/jobs/job-123/attempts/attempt-1/stdout.log
data/artifacts/jobs/job-123/attempts/attempt-1/stderr.log
data/artifacts/jobs/job-123/attempts/attempt-1/metadata.json
```

### Database fields

Use existing fields on `job_attempts`:

```text
stdout_path TEXT NULL
stderr_path TEXT NULL
```

Add if not present:

```text
artifact_dir TEXT NULL
```

Recommended `job_attempts` fields:

```text
stdout_path
stderr_path
artifact_dir
```

### Worker behavior

The Worker Agent should:

1. Create artifact directory when an attempt starts.
2. Stream container stdout to `stdout.log`.
3. Stream container stderr to `stderr.log`.
4. Write `metadata.json` with container ID, image, command, start/end timestamps, and exit code.
5. Emit lifecycle events with log/artifact paths.

### Control-plane behavior

The control-plane can expose simple read endpoints later:

```http
GET /api/jobs/{jobId}/attempts/{attemptId}/logs/stdout
GET /api/jobs/{jobId}/attempts/{attemptId}/logs/stderr
```

For the beginning implementation, it is acceptable to only record paths and show a stubbed log preview.

### Important limitation

Local filesystem artifacts are acceptable for the first implementation, but they are not durable across worker loss unless workers share a mounted volume.

Document this limitation.

Future production path:

```text
Local files -> shared volume -> MinIO/S3/object storage
```

Do not implement object storage yet.

---

## Suggested implementation order

Implement these refinements in this order:

1. `A` Job Admission Controller
2. `F` Scheduler Policy Interfaces
3. `G` Worker Executor Abstraction
4. `H` Local Log / Artifact Store
5. `E` Capacity Snapshot TTL
6. `B` Cancellation Flow
7. `C` Retry Backoff
8. `D` Dead-Letter State

This order keeps the codebase clean before adding failure and cancellation complexity.

---

## Summary of schema changes

Required additions:

```text
jobs.next_retry_at TIMESTAMPTZ NULL
job_attempts.artifact_dir TEXT NULL
```

Confirm these already exist or add if missing:

```text
job_attempts.stdout_path TEXT NULL
job_attempts.stderr_path TEXT NULL
clusters.capacity_snapshot JSONB NULL
clusters.last_capacity_report_at TIMESTAMPTZ NULL
jobs.last_error TEXT NULL
jobs.finished_at TIMESTAMPTZ NULL
```

No new tables are required for A-H.

---

## Summary of new modules/classes

Control-plane:

```text
admission/
  JobAdmissionController
  JobAdmissionPolicy
  JobAdmissionResult

scheduler/policy/
  GlobalSchedulingPolicy
  BestFitClusterPolicy

cluster/placement/
  LocalPlacementPolicy
  LeastLoadedWorkerPolicy

cluster/recovery/
  RetryBackoffPolicy

jobs/
  JobCancellationService
```

Worker-agent:

```text
executor/
  JobExecutor
  DockerJobExecutor
  ExecutionHandle
  ExecutionStatus

artifacts/
  ArtifactStore
  LocalArtifactStore
```

Common module:

```text
common/
  messaging/
    command/cancel
    command/run
  domain/
    JobStatus
    AttemptStatus
    RegionMode
```

---

## What not to add yet

Do not add the following as part of this supplement:

- CDC outbox
- full microservice split
- Kubernetes executor
- ML scheduler
- object storage
- project/namespace tenancy
- quota/fair-share scheduling
- leader election
- distributed tracing
- benchmark/ML prediction tables

These remain future extensions.
