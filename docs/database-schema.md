# Database Schema

Flyway V3 adds user display/profile fields, normalized-email uniqueness, OAuth identity mappings, per-user defaults, and standard Spring Session JDBC tables. V4 adds nullable `job_submissions.deadline_at` plus its partial index. V5 widens Spring Session's principal-name column to the accepted 254-character email limit. V1 and V2 remain immutable, and seeded legacy jobs remain owned by the passwordless legacy identity.

PostgreSQL is initialized by the one-shot `postgres-migrate` Compose service before the control plane starts. The single executable Flyway migration history lives at:

```text
backend/control-plane/src/main/resources/db/migration
```

The schema includes:

- users
- job_submissions
- jobs
- job_attempts
- clusters
- workers
- resource_allocations
- job_events
- outbox_events

The first version intentionally omits raw log, benchmark, ML, recurring schedule, and scheduler-decision tables.

## Migration History

- `V1__initial_schema.sql`: core tables, foreign keys, partial unique indexes, local user, two clusters, and five logical workers.
- `V2__scheduler_runtime_hardening.sql`: retry due time, artifact directory, domain check constraints, scheduler indexes, and initial cluster capacity snapshots.
- `V3__auth_sessions_and_user_settings.sql`: user profiles, normalized-email uniqueness, OAuth identities, per-user defaults, and JDBC-backed sessions.
- `V4__job_deadlines.sql`: optional deadlines and the partial deadline index.
- `V5__widen_session_principal_name.sql`: aligns the persisted session principal with the 254-character email contract.

## Important Keys

- `job_submissions.user_id -> users.id`
- `jobs.submission_id -> job_submissions.id`
- `jobs.current_attempt_id -> job_attempts.id`
- `job_attempts.job_id -> jobs.id`
- `job_attempts.cluster_id -> clusters.id`
- `job_attempts.worker_id -> workers.id`
- `workers.cluster_id -> clusters.id`
- `resource_allocations.job_attempt_id -> job_attempts.id`
- `job_events.job_id -> jobs.id`
- `job_events.job_attempt_id -> job_attempts.id`

The application must additionally verify that `jobs.current_attempt_id`, when populated, belongs to the same job.

## Concurrency Constraints

- Attempt numbers are unique per job.
- A job has at most one active routed/assigned/starting/running attempt.
- A worker name is unique within its cluster.
- An attempt has at most one active resource allocation.
- Retry jobs are indexed by `next_retry_at`.
- Pending outbox rows are indexed by status and availability time for `FOR UPDATE SKIP LOCKED` polling.

## Local Seed Identities

```text
local-user
eu cluster: worker-eu-a, worker-eu-b, worker-eu-c
am cluster: worker-am-a, worker-am-b
```
