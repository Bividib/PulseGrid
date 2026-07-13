# Scheduling policies

PulseGrid selects one job globally, one cluster, then one worker. PostgreSQL locks and state transitions remain authoritative; a policy is a deterministic ranking function, not a second source of state.

## Global job selection

- `fifo` (default): oldest eligible queued time, then stable job ID.
- `priority-aging`: effective priority increases once per configured positive aging interval; queued time and job ID break ties, preventing starvation.
- `shortest-job-first`: lowest positive runtime estimate first. Missing or invalid estimates fall back deterministically behind estimated jobs, then FIFO ordering.
- `least-slack`: smallest remaining deadline slack first. Jobs without a usable deadline fall back behind deadline-bearing jobs, then FIFO ordering.

## Placement

- Cluster `best-fit` (default): chooses a feasible fresh cluster while minimizing residual capacity.
- Worker `least-loaded` (default): chooses the feasible worker with the greatest available capacity.
- Worker `best-fit`: minimizes residual capacity after placement.
- Worker `spread`: prefers the least occupied feasible worker.

All policies retain stable tie-breakers. Unknown policy IDs and non-positive priority-aging intervals fail application startup instead of silently changing behavior. Admission and the worker both enforce the configured image policy; scheduling never bypasses it.

Configure the policy IDs with `PULSEGRID_SCHEDULER_JOB_POLICY`, `PULSEGRID_SCHEDULER_CLUSTER_POLICY`, and `PULSEGRID_SCHEDULER_LOCAL_POLICY`. The UI policy endpoint reports the active configured IDs; a restart is required after changing them.
