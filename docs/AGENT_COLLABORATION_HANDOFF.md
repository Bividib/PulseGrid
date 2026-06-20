# PulseGrid Agent Collaboration Handoff

## Purpose

This document gives a new Codex session enough context to continue the backend
implementation in the same collaborative style used so far.

The project belongs to the user. Do not implement the entire roadmap
autonomously. Work like a senior engineer onboarding a junior developer:

1. Read the relevant part of `IMPLEMENTATION.md` and the existing code first.
2. Explain the subsystem and important design decisions.
3. Implement the repetitive infrastructure, integration plumbing, and tests.
4. Give the user a meaningful, bounded production-code ticket.
5. Let the user implement it.
6. Review the user's code, explain defects and tradeoffs, make necessary
   corrections, and add the tests.
7. Run the complete backend test suite before moving to the next milestone.

The user wants to write a substantial amount of code, especially code involving
scheduler behavior, distributed-state decisions, failure handling, resource
accounting, idempotency, and other functionality they may need to explain in an
interview.

## Authoritative Sources

Read these before making architectural changes:

- `IMPLEMENTATION.md`: complete product design and milestone roadmap.
- `supplement.md`: additional requirements incorporated into the roadmap.
- `docs/architecture.md`: current local deployment architecture.
- `docs/database-schema.md`: database intent.
- `docs/event-topics.md`: Solace queues, topics, envelopes, and delivery model.
- Existing Java code and tests: source of truth for what is actually complete.

If documentation and code disagree, identify the disagreement explicitly. Do not
silently force the code to match an old example.

## Collaboration Rules

### What Codex should usually implement

- Spring configuration and dependency wiring.
- JDBC repositories and straightforward query projections.
- Message serialization and transport adapters.
- Docker Compose, Solace, Flyway, and local environment configuration.
- DTOs, records, controllers, and mechanical mappings.
- Test fixtures, unit tests, integration tests, and regression tests.
- Repetitive error handling and documentation.

### What the user should usually implement

- Scheduling policy algorithms.
- Candidate filtering and scoring decisions.
- Heartbeat ordering and health-state transitions.
- Resource allocation invariants.
- Idempotency and fencing decisions.
- Retry classification and recovery decisions.
- Executor lifecycle state machines.
- Other concise pieces with important reasoning behind them.

Do not rigidly follow this split when a milestone suggests a better learning
task. The goal is meaningful participation, not assigning arbitrary line counts.

### How to write a user ticket

Each ticket should include:

- A short ticket ID and title.
- Why the work exists.
- Exact files or packages involved.
- Required behavior and invariants.
- Explicit non-goals.
- Acceptance criteria.
- Two or three hints, without providing the full implementation.

Codex should normally write the tests after the user completes the production
code, unless the user asks to practice testing.

## Backend Coverage Goal

Completing all milestones will expose the user to every important backend
subsystem, but does not require artificially editing every Java file.

The user should read and understand supporting enums, DTOs, configuration
classes, constants, and application bootstrap files. They only need to edit a
file when the behavior genuinely requires it.

Expected coverage:

| Area | Milestones |
| --- | --- |
| Shared contracts, statuses, topics, envelopes | 2-4, 7-11 |
| API, admission, submission, persistence | 2 |
| Outbox and Solace messaging | 3 |
| Worker identity, heartbeat, registry, health | 4, 10, 12 |
| Scheduler and placement policies | 5 |
| Global routing and database locking | 6 |
| Regional placement and resource allocation | 7 |
| Worker executor and artifact storage | 8 |
| Docker execution and lifecycle persistence | 9 |
| Capacity aggregation and TTL | 10 |
| Cancellation | 11 |
| Recovery, retries, leases, and dead letter | 12 |
| Dashboard projections and realtime transport | 13 |
| Additional scheduler algorithms | 14 |
| Metrics, failure simulation, integration tests | 15 |

## Current Git State

At the time this handoff was written:

- Branch: `dev`
- Last completed foundation commit: `a17e298 add registry handling`
- Milestones 1-3 are implemented.
- Most of the Milestone 4 foundation is implemented.
- The active user ticket PG-104 is not complete.
- `WorkerRegistry.java` contains the user's commented first scaffold for
  `markStaleWorkers`.

Always run `git status` and inspect the latest commits because this section may
become stale after work continues.

Do not revert user work. If a partial implementation exists, review and continue
from it.

## Completed Work

### Milestone 1: Infrastructure

- PostgreSQL and Solace Compose services.
- Flyway schema and seeded EU/Americas clusters and workers.
- Solace VPN, users, durable queues, subscriptions, and broker DLQ.
- Java 21 multi-module Spring Boot backend.

### Milestone 2: Admission and submission

- Job request validation and structured admission failures.
- Region and configured-capacity admission policies.
- Immediate jobs become `QUEUED`; future jobs become `CREATED`.
- Submission, job, and due-job outbox records are transactional.
- Job list and detail queries.
- Admission policies are Spring-managed and tested.
- Failed admission performs no database writes.

Important design decision: admission checks configured total cluster capacity,
not transient free capacity. A valid job should queue when a cluster is busy,
not be permanently rejected.

### Milestone 3: Outbox and typed messaging

- Versioned `EventEnvelope<T>` with IDs, correlation ID, timestamp, and payload.
- Typed run, cancellation, heartbeat, queued-job, and lifecycle contracts.
- Central message types, topic names, and queue names.
- Outbox rows are claimed using a short database availability lease.
- Broker publishing happens outside the row-locking transaction.
- Each publish succeeds or fails independently.
- Failures use capped exponential retry backoff.
- Exhausted rows become application-level `DEAD_LETTER`.
- Stable IDs support at-least-once consumer idempotency.
- Worker command JSON is deserialized and validated before reaching execution.

Important design decision: a successful broker publish followed by a failed
database update can produce a duplicate. Consumers must deduplicate using the
stable message/event ID.

### Milestone 4 foundation

- Durable worker identity uses the seeded PostgreSQL UUID.
- Human-readable worker name remains part of Solace topic and queue paths.
- Worker configuration carries UUID, name, region, and configured capacity.
- Heartbeats carry worker UUID, process-session UUID, name, region, total and
  available resources, sequence, status, tags, and observed time.
- Process-session UUID allows heartbeat sequence numbers to restart safely after
  a worker process restart.
- Configured workers are loaded from PostgreSQL into the in-memory registry.
- Unknown workers and mismatched identity/capacity are rejected.
- Duplicate and out-of-order heartbeat sequences cannot regress registry state.
- Freshness is calculated from control-plane receipt time, not worker wall time.
- Routine heartbeats do not write PostgreSQL.
- Status changes are persisted through `WorkerStatusStore`.
- `GET /api/workers` and `GET /api/clusters` exist.

## Active Ticket: PG-104 Worker Health Monitor

### Goal

Turn a worker from `HEALTHY` to `SUSPECT` when its most recent heartbeat receipt
has crossed the configured freshness threshold. Persist only real transitions.

### User-owned implementation

Add this method to:

`backend/control-plane/src/main/java/com/pulsegrid/controlplane/cluster/registry/WorkerRegistry.java`

```java
public List<WorkerSnapshot> markStaleWorkers()
```

Required behavior:

1. Examine workers atomically using `ConcurrentHashMap.computeIfPresent`.
2. Capture `clock.instant()` once at the beginning of the scan.
3. A worker is stale when:

   ```text
   receivedAt != null
   receivedAt + staleAfter <= now
   ```

4. Change only `HEALTHY` workers to `SUSPECT`.
5. Preserve every other `WorkerSnapshot` field.
6. Do not change `REGISTERED`, `DRAINING`, `SUSPECT`, `UNHEALTHY`, or `OFFLINE`.
7. Return only snapshots that actually changed.
8. Avoid mutating a shared non-thread-safe `ArrayList` inside concurrent map
   callbacks. The current scan is sequential, but use a collection choice whose
   safety is obvious or collect transitions carefully.

Create:

`backend/control-plane/src/main/java/com/pulsegrid/controlplane/cluster/registry/WorkerHealthMonitor.java`

It should be a Spring component with a scheduled method:

```java
@Scheduled(fixedDelayString =
        "${pulsegrid.worker-registry.health-check-interval-ms:1000}")
public void checkWorkerHealth()
```

Inject `WorkerRegistry` and `WorkerStatusStore`. Persist every snapshot returned
by `markStaleWorkers()`.

### Non-goals

- Do not transition `SUSPECT` to `UNHEALTHY` yet.
- Do not release allocations or retry jobs yet.
- Do not publish worker-unhealthy events yet.
- Do not add tests. Codex should review the implementation and add them.

### Acceptance criteria

- A fresh `HEALTHY` worker remains `HEALTHY`.
- A stale `HEALTHY` worker becomes `SUSPECT`.
- Repeated scans return no additional transition for the same worker.
- `DRAINING` and terminal/inactive statuses remain unchanged.
- Only the first real transition is persisted.
- Full Maven reactor tests pass on Java 21.

### Hints

- Reuse the existing `isStale(snapshot, now)` helper.
- Java records are immutable, so construct a replacement snapshot.
- A small helper such as `withStatus(snapshot, WorkerStatus.SUSPECT)` can avoid
  an unreadable constructor inside the map callback.

## Milestone-by-Milestone Collaboration Plan

The exact ticket can change after code inspection. This is the intended learning
split, not permission to implement future milestones blindly.

### Milestone 4: Worker heartbeats and identity

- Codex: identity/configuration, database catalog, REST projection, persistence,
  heartbeat/session plumbing, tests.
- User: stale health transition and scheduled monitor.
- Codex after user: review, correct concurrency/state issues, add tests, verify.

### Milestone 5: Scheduler policy boundaries

- Codex: candidate records, policy interfaces, repository/query adapters, test
  builders.
- User: implement at least FIFO job selection and one cluster/worker selection
  policy.
- Discussion focus: deterministic ordering, tie breakers, `ANY`/`PREFER`/
  `REQUIRE`, stale candidates, fit versus score, and policy purity.

### Milestone 6: Global routing

- Codex: transactional repository operations, outbox mapping, scheduled/event
  triggers, locking test harness.
- User: orchestrate job selection and cluster selection through the policy
  boundaries, including the no-eligible-cluster path.
- Discussion focus: `FOR UPDATE SKIP LOCKED`, idempotency, transaction scope,
  and why policy code must stay separate from locking.

### Milestone 7: Regional placement

- Codex: typed command adapter, allocation SQL, fencing-token plumbing, outbox
  records, integration test setup.
- User: implement worker filtering/rechecking and local placement orchestration.
- Discussion focus: capacity races, active allocation invariants, generation
  numbers, fencing, duplicate placement commands.

### Milestone 8: Executor and artifact foundations

- Codex: safe filesystem plumbing and artifact metadata.
- User: implement active-execution handle management and duplicate run-command
  protection through a `JobExecutor` abstraction.
- Discussion focus: transport versus domain boundaries and path traversal.

### Milestone 9: Docker execution and lifecycle

- Codex: docker-java configuration, log streaming adapters, lifecycle
  serialization, persistence plumbing.
- User: implement the execution lifecycle/state coordination or timeout/cancel
  handling.
- Discussion focus: asynchronous execution, cleanup, terminal states, stale
  lifecycle events, and resource release.

### Milestone 10: Capacity reporting and TTL

- Codex: scheduled publication and persistence adapters.
- User: implement fresh-worker aggregation and cluster eligibility.
- Discussion focus: static capacity versus available capacity and freshness TTL.

### Milestone 11: Cancellation

- Codex: API endpoint, typed transport, persistence helpers.
- User: implement idempotent cancellation state transitions.
- Discussion focus: cancellation racing assignment, start, completion, and retry.

### Milestone 12: Recovery, retry, and dead letter

- Codex: sweep queries, retry scheduling plumbing, event/outbox persistence.
- User: implement recovery classification and backoff decisions.
- Discussion focus: leases, lost attempts, local versus global retry, required
  regions, and idempotent repeated sweeps.

### Milestone 13: Dashboard and realtime

- Codex can implement most frontend/backend projection plumbing using the
  existing screenshots and design system.
- User should own at least one backend projection or user workflow end to end.
- Validate desktop and mobile UI with Playwright.

### Milestone 14: Additional scheduling policies

- This should be strongly user-owned.
- Codex supplies interfaces, fixtures, review, benchmarks, and tests.
- User implements priority aging, SJF fallback behavior, and deadline/least-slack
  logic.

### Milestone 15: Observability and failure simulation

- Codex: repetitive Micrometer instrumentation and documentation.
- User: choose and implement at least one failure scenario and explain the
  resulting metrics/state transitions.

## Review Standards

When reviewing user code, prioritize:

1. Incorrect distributed-state behavior.
2. Lost or silently acknowledged messages.
3. Idempotency and stale-message problems.
4. Database transaction and locking errors.
5. Capacity/accounting races.
6. Missing validation at trust boundaries.
7. Tests for the above behavior.

Explain why a correction is needed. Do not simply replace the user's code with a
larger implementation without walking through the reasoning.

## Verification Commands

Java 21 is installed at:

```text
C:\Program Files\Java\jdk-21.0.10
```

Run the full backend suite from `backend`:

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-21.0.10'
$env:Path="$env:JAVA_HOME\bin;$env:Path"
mvn test
```

Also run:

```powershell
git diff --check
docker compose config --quiet
```

Docker Desktop may not be running. If live integration verification cannot run,
state that clearly rather than claiming it passed.

## Instructions For The Next Codex Session

1. Read this file and the relevant milestone in `IMPLEMENTATION.md`.
2. Run `git status` and inspect the user's current PG-104 changes.
3. Do not implement PG-104 unless the user asks for help or says it is complete.
4. When the user reports completion:
   - review `WorkerRegistry.markStaleWorkers`;
   - review `WorkerHealthMonitor`;
   - make necessary corrections;
   - add focused registry and monitor tests;
   - run the complete Maven suite;
   - explain the state/concurrency decisions.
5. Mark Milestone 4 complete only when all acceptance criteria pass.
6. Then inspect Milestone 5 and propose a fresh senior/intern work split before
   implementing it.

