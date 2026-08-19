# PulseGrid Review Knowledge Bank

This document records recurring defects found during implementation and review. Consult it before changing scheduling, worker lifecycle, broker handling, local process management, or shared UI components.

## Correctness Invariants

| Problem encountered | Invariant to preserve | Prevention and regression coverage |
| --- | --- | --- |
| A newer event payload broke consumers of older envelopes. | Versioned broker events remain readable across rolling upgrades. | Treat new fields as optional or provide compatibility constructors; test old and new payload shapes. |
| A failed local worker launch left topology, registry, database, broker, or process state behind. | A multi-system state change either completes or compensates every completed side effect. | Track completed steps, compensate in reverse order, retain suppressed cleanup failures, and test each failure boundary. |
| Telemetry collection applied a full timeout serially to every container. | One user request has one bounded deadline, independent of item count. | Run independent probes concurrently or calculate remaining deadline; test slow and failed probes. |
| Deferred or routing-disabled workers became schedulable after bootstrap or heartbeat reconciliation. | `routing_enabled=false` is an admission fence at every durable and in-memory placement boundary. | Preserve a non-schedulable lifecycle state, gate both global and regional SQL on routing, and test a READY worker with routing disabled. |
| Two concurrent Add Worker requests overbooked cluster capacity. | Capacity validation and reservation are one serialized transaction per cluster. | Lock the cluster row before reading allocated capacity and inserting; run a concurrent PostgreSQL regression test. |
| A PID file could refer to an unrelated process after operating-system PID reuse. | A managed process identity is `(pid, start time)`, not PID alone. | Persist the start instant beside the PID; never kill on a mismatch or missing identity; test matching and reused PIDs. |
| A child process survived when startup bookkeeping failed. | If PulseGrid cannot durably track a child process, it must terminate it immediately. | Kill the process tree and remove partial identity files before returning an error. |
| Local-topology bootstrap ran in deployments without a topology file. | Optional local runtime management must not become a production startup dependency. | Gate bootstrap and provisioning on the explicit runtime-management property; validate Docker Compose with default settings. |
| A positive throughput change was shown as a regression. | Trend colour reflects metric semantics, not only the numeric sign. | Higher throughput is favourable; higher latency/error rate is unfavourable. Keep this mapping explicit near the renderer. |
| Broker deletion reported success while a browsed message remained unsettled. | Destructive broker actions are confirmed against broker state, not optimistic UI state. | Use the broker browse/settlement contract correctly, refresh after mutation, and retain error context. |
| Confirmation dialogs stayed open after a failed mutation. | A completed confirmation action closes the modal; the page-level error remains visible and retryable. | Close in a `finally` path and cover both success and failure interaction states. |
| Dead-letter retries could replay stale commands. | Retry is an idempotent, state-validated application action, not blind redelivery. | Validate correlation, destination, current job/worker state, fencing token, and command expiry before publishing. |
| Light-only component colours leaked into dark mode. | Shared components use semantic theme tokens in every state. | Avoid literal white/background values; audit forms, menus, table footers, dialogs, and empty states in both themes. |
| UI cards, menus, and controls drifted from the reference layout. | Reused concepts have one component scale, spacing system, and interaction pattern. | Prefer shared components and visually compare the live page at the target viewport after changes. |
| An `operator` role was introduced despite the internal-tool trust model. | Every authenticated PulseGrid user currently has the same administrative capability. | Do not add role-gated controls without a new product decision; retain authentication and document that the model must be revisited before multi-tenant use. |
| A retired worker was recreated from a stale local-topology entry during bootstrap. | `retired_at` is a durable tombstone that configuration reconciliation must never clear. | Preserve retirement in upserts, skip retired registry entries, and test stale topology against a retired database row. |
| Worker deletion stopped the process before preventing new placements. | Destructive worker removal establishes a durable scheduling fence before external cleanup. | Disable routing and enter `KILLING` transactionally, reject active attempts, retire durably, then clean process, registry, topology, and broker resources after commit. |
| Retried jobs inflated throughput and latency for every cluster that handled an earlier attempt. | Job-level cluster metrics belong to the current/completing attempt; attempt-level metrics may include every attempt. | Carry `current_attempt_id` into metric rows and regression-test a job that retries on a second cluster. |
| A worker with no heartbeat was sampled as zero seconds old. | Missing telemetry means unknown or unavailable, never healthy zero usage or zero age. | Do not fabricate samples for absent measurements; let availability queries fall back to unavailable and test a never-started worker. |

## Review Checklist

- Identify the durable source of truth and every projection or external side effect being updated.
- Check retries, duplicates, stale messages, out-of-order events, and partial failure after each side effect.
- Lock the durable aggregate before validating and reserving shared capacity.
- Enforce lifecycle and routing fences in both candidate selection and final transactional admission.
- Validate filesystem and process identity before destructive actions.
- Add a focused regression test that reproduces the reviewed failure mode.
- Run Java 21 backend tests, the frontend production build, PowerShell parsing, `docker compose config --quiet`, and `git diff --check` when relevant.
- Visually inspect affected light and dark UI states when layout or theming changes.
- Treat tombstones, missing observations, and terminal states as explicit domain values rather than defaults to active, zero, or healthy.
- For destructive lifecycle operations, test active-work races, duplicate requests, transaction rollback, and post-commit cleanup failure independently.
