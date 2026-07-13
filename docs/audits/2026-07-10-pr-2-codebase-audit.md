# PulseGrid PR 2 Codebase Audit

Date: 2026-07-10
Branch audited: `dev`
PR: https://github.com/Bividib/PulseGrid/pull/2
Base: `origin/main` at `d151da2`
Head: `origin/dev` at `c61b6a6`

## Scope

This audit focused on the current PR diff plus the surrounding runtime flow:

- global scheduling and cluster selection
- regional placement and durable assignment
- attempt lifecycle, cancellation, retry, recovery, and outbox publication
- worker command handling, Docker execution, artifacts, and lifecycle events
- dashboard API wiring and realtime projection
- maintainability, test strategy, and AI-agent workflow

The PR is very large: 202 changed files, about 8,962 additions and 464 deletions. That size is the main reason automated reviewers keep finding new issues after each fix. The branch touches too many failure domains at once.

## Verification Run

Commands I ran locally:

```powershell
git diff --check origin/main...origin/dev
mvn test
npm run build
npm run test:e2e
docker compose config --quiet
```

Results:

- `mvn test`: passed. Backend reactor built successfully with 9 common tests, 105 control-plane tests, and 13 worker-agent tests.
- `npm run build`: passed.
- `npm run test:e2e`: passed, 14 Playwright tests.
- `docker compose config --quiet`: passed.
- `git diff --check origin/main...origin/dev`: failed due to trailing whitespace in `WorkerHealthMonitor.java`.

Note: Maven emitted expected noisy stack traces from tests that intentionally simulate broker/websocket failures.

## Merge Recommendation

Do not merge PR #2 yet. Fix the blockers below, rerun the verification commands, then request one final Codex review. After that, stop the loop unless the final review finds a true P1/P2 correctness issue.

## Blockers

### P1: Started containers can keep running if metadata or lifecycle publication fails

File: `backend/worker-agent/src/main/java/com/pulsegrid/worker/executor/WorkerRunCommandService.java`

Evidence:

- `jobExecutor.start(...)` returns a handle at line 103.
- started metadata and lifecycle publication happen at lines 105-106.
- the catch block starts at line 144.
- if the handle exists, the catch path publishes failure/cancelled metadata but never stops the already-started container.

Why it matters:

If `artifactStore.writeStartedMetadata(...)` or `lifecyclePublisher.publishStarted(...)` throws after Docker has started the container, the control plane can later mark the attempt failed or retry it while the original container is still running. That creates duplicate side effects and leaked Docker resources.

Suggestion:

Track whether the handle was started and whether execution reached `await`. In the catch block, call a best-effort `jobExecutor.cancel(handle)` when `handle != null` and the code has not already awaited terminal completion. Add a regression test where `publishStarted` throws after `start`.

### P1: Failed/lost events after `CANCEL_REQUESTED` can break retry handling

Files:

- `backend/control-plane/src/main/java/com/pulsegrid/controlplane/cluster/regional/JdbcAttemptLifecycleRepository.java`
- `backend/control-plane/src/main/resources/sql/regional/lifecycle/mark-job-retrying.sql`

Evidence:

- `activeForTerminal(...)` accepts `CANCEL_REQUESTED` jobs at line 310.
- `recordFailed(...)` and `recordLost(...)` both call `applyFailureOutcome(...)` when terminal failure/lost events arrive.
- `applyFailureOutcome(...)` calls `markJobRetrying(...)` when retries remain.
- `mark-job-retrying.sql` only updates jobs whose status is `ROUTED`, `SCHEDULED`, `STARTING`, or `RUNNING`; it excludes `CANCEL_REQUESTED`.

Why it matters:

If a user cancels a running job and then the worker reports failure or recovery marks the attempt lost while retries remain, the Java path accepts the event but the SQL update refuses to move the job to `RETRYING`. The repository then throws after prior transition work, the transaction rolls back, and the lifecycle message can redeliver repeatedly.

Suggestion:

Decide the intended semantics for failure after cancellation. I would not retry a user-cancelled job. Treat matching terminal/lost events after `CANCEL_REQUESTED` as cancellation completion or final cancellation cleanup. Add tests for:

- `CANCEL_REQUESTED` + failed event + retries remaining
- `CANCEL_REQUESTED` + lost recovery + retries remaining

### P2: Placement does not retry another worker when the durable worker state says unavailable

File: `backend/control-plane/src/main/java/com/pulsegrid/controlplane/cluster/regional/RegionalPlacementServiceImpl.java`

Evidence:

- the service loops through `remainingWorkers` at lines 55-82.
- `canRetryDifferentWorker(...)` only retries `INSUFFICIENT_CAPACITY`.
- `WORKER_NOT_AVAILABLE` is recorded as placement rejected at line 118 instead of trying the next candidate.

Why it matters:

This is the latest active Codex review comment and it still looks valid. In a multi-worker cluster, one stale in-memory worker choice should not cause the attempt to fail if another eligible worker is still available.

Suggestion:

Include `WORKER_NOT_AVAILABLE` in `canRetryDifferentWorker(...)`. Add or update the existing `recordsWorkerUnavailableWithoutRetryingAnotherWorker` test so it expects retry to the second worker.

### P2: Docker cleanup is skipped when log copying fails

File: `backend/worker-agent/src/main/java/com/pulsegrid/worker/executor/DockerJobExecutor.java`

Evidence:

- success path calls `copyLogs(handle)` and then `removeContainer(handle)` at lines 64-65.
- timeout path calls `copyLogs(handle)` and then `removeContainer(handle)` at lines 71-72.
- if `copyLogs(...)` throws, control jumps to the catch block at line 74 and `removeContainer(...)` is skipped.

Why it matters:

Log copying is an artifact operation, not the source of truth for container lifetime. A failure to read Docker logs should not leave completed or timed-out containers around. Over time this leaks containers and volumes.

Suggestion:

Put cleanup in a `finally` block inside `await`, or use a helper that always attempts `removeContainer(handle)` after wait/timeout even if log capture fails. Preserve the log-copy failure as the returned failure reason or metadata.

### P3: Branch fails whitespace validation

File: `backend/control-plane/src/main/java/com/pulsegrid/controlplane/cluster/registry/WorkerHealthMonitor.java`

Evidence:

`git diff --check origin/main...origin/dev` reports trailing whitespace at line 11.

Suggestion:

Remove the whitespace and rerun `git diff --check`.

## Important Follow-Ups

### P2: Repository tests mock JDBC too heavily

Files affected:

- `JdbcAttemptLifecycleRepositoryTest`
- `JdbcRegionalPlacementRepositoryTest`
- `JdbcRegionalCancellationRepositoryTest`
- `GlobalSchedulerStoreTest`
- `OutboxStoreTest`
- other `NamedParameterJdbcTemplate` tests

Evidence:

The tests mock `NamedParameterJdbcTemplate` and `ResultSet` instead of exercising actual SQL against PostgreSQL or a close substitute. This is why predicate bugs like the `CANCEL_REQUESTED` retry mismatch can pass tests.

Suggestion:

Keep unit tests for pure policy classes. For SQL-heavy repositories, add a small set of real database tests using Testcontainers/PostgreSQL or another migration-backed integration test harness. Start with lifecycle, placement, cancellation, scheduler locking, and recovery.

### P2: Dashboard silently falls back to demo data on API failure

File: `frontend/src/App.tsx`

Evidence:

- `jobsOffline`, `clustersOffline`, and `workersOffline` are read at lines 933-935.
- failures are replaced with `demoJobs`, `demoClusters`, and `demoWorkers` at lines 936-938.

Why it matters:

For a real operational dashboard, silently showing fake healthy jobs/workers when the backend is down is dangerous. It hides outage and correctness issues during manual testing.

Suggestion:

For authenticated/dashboard routes, show an explicit offline/error state. Keep demo data only for public marketing pages or an explicit demo mode flag.

### P2: Runtime Docker execution has no image or command policy

Files:

- `backend/control-plane/src/main/java/com/pulsegrid/controlplane/api/JobSubmissionRequest.java`
- `backend/worker-agent/src/main/java/com/pulsegrid/worker/executor/DockerJobExecutor.java`
- `docker-compose.yml`

Evidence:

- API accepts any non-blank image up to 500 chars and command up to 4000 chars.
- worker executes `sh -lc command` at `DockerJobExecutor.java:40`.
- workers mount `/var/run/docker.sock` in `docker-compose.yml:18`.

Why it matters:

This is acceptable for a local-first research prototype only if explicitly trusted. It is not safe for multi-user or exposed deployments. A submitted job effectively gets access to the host Docker daemon through the worker.

Suggestion:

Document this as a trust boundary before merge. Before any shared deployment, add image allow/deny policy, user identity/quota, network/resource restrictions, and a safer worker isolation story.

### P3: Frontend still contains hard-coded operational demo timestamps

File: `frontend/src/App.tsx`

Evidence:

- demo rows and filters contain fixed May 2025 dates.
- worker table renders `May 22, 2025 10:24:31 AM` before the real relative heartbeat at line 859.

Suggestion:

Remove hard-coded operational timestamps from the authenticated dashboard. Use real fields, relative time, or `-` when data is missing.

### P3: `dev` does not include top-level `AGENTS.md`

Evidence:

`AGENTS.md` is merged to `main`, but the current `dev` branch does not contain it.

Why it matters:

Agents working directly on `dev` do not see the repository guidance that was created to prevent over-engineering and review churn.

Suggestion:

Merge or rebase `dev` from `main` after the current PR is handled. Avoid changing this PR just for `AGENTS.md` unless you are already updating the branch for blocker fixes.

## Older PR Comments That Look Addressed

The PR still has unresolved or outdated GitHub threads. Do not treat every visible thread as an instruction to keep changing code.

These look addressed in the current head:

- Scheduled `CREATED` jobs: `lock-eligible-jobs.sql` now includes due `CREATED` jobs.
- Capacity TTL: `ClusterCapacityReporter` now refreshes cluster capacity snapshots from live workers and reservations.
- Aggregate cluster fit vs per-worker fit: `BestFitClusterPolicy` now also checks `workerAvailableResources`.
- Artifact roots: both Docker Compose and `pulsegrid.ps1` now configure the control plane and workers to share the artifact root.
- Running attempt recovery: `mark-attempt-running.sql` now sets `lease_expires_at` from `startedAt + timeout_seconds`, and recovery includes `RUNNING`.
- Terminal events after cancel request: `activeForTerminal(...)` includes `CANCEL_REQUESTED`, though the retry-after-cancel case above still needs fixing.
- Worker execution map growth: `WorkerRunCommandService` removes active executions in `finally` and keeps a bounded terminal fingerprint cache.

## Design And Maintainability Notes

### The PR is too large for one review cycle

This PR combines global scheduling, regional placement, recovery, cancellation, Docker execution, artifacts, API reads, realtime projection, and frontend wiring. Those are separate behavioral surfaces. Even if every individual class is reasonable, the combined diff forces reviewers to discover new cross-flow interactions after each fix.

Suggested split pattern for future work:

1. Scheduler and placement persistence only.
2. Worker command execution and artifacts only.
3. Attempt lifecycle and recovery only.
4. Cancellation only.
5. Runtime read APIs and realtime projection only.
6. Frontend wiring only.

Each slice should include its own tests and stop criteria.

### Some interfaces are useful; some are noise

Useful boundaries:

- persistence repositories with multiple callers or transactional contracts
- policies where multiple implementations are expected
- worker executor boundary, because Docker is a real external dependency

Questionable boundaries:

- one-method service interfaces with exactly one implementation and no external contract
- interfaces added only to make mocking easier
- adapters like `ClusterReader` where concrete service injection would be simpler

Suggestion:

Do not refactor all interfaces now. For future tasks, ask the implementation agent: "Do not introduce a new interface unless there are at least two real implementations, a framework boundary, or a test seam that cannot be achieved cleanly otherwise."

### `JdbcAttemptLifecycleRepository` is doing too much

File: `backend/control-plane/src/main/java/com/pulsegrid/controlplane/cluster/regional/JdbcAttemptLifecycleRepository.java`

This class owns state validation, SQL dispatch, retry policy application, job event insertion, lifecycle outbox insertion, allocation release, and terminal/cancel/lost semantics. It is not unworkable, but it is now the hardest class to reason about.

Suggestion:

Do not split it during the current PR unless required for a blocker. After merge, consider a dedicated follow-up to clarify lifecycle state transitions with a table-driven test matrix before refactoring.

## How To Use AI Tools Without Burning Credits

### Treat GitHub Codex review as a high-signal PR reviewer, not a full auditor

Official Codex docs say the GitHub reviewer reviews the pull request diff, follows repository guidance, and focuses on serious issues. In GitHub it is intended to keep comments focused on high-priority risks:

- https://developers.openai.com/codex/integrations/github
- https://developers.openai.com/codex/use-cases/github-code-reviews

Use it for:

- final PR safety pass
- catching regressions
- finding missing tests tied to the diff

Do not use it for:

- broad architecture audits
- repeated review after every tiny commit
- asking it to discover every maintainability problem in a large codebase

### Put durable rules in `AGENTS.md`

Official docs say Codex reads `AGENTS.md` before working:

- https://developers.openai.com/codex/guides/agents-md
- https://developers.openai.com/codex/concepts/customization

Keep `AGENTS.md` short and forceful. It should define:

- test commands
- review priorities
- abstraction rules
- package boundaries
- what not to overbuild

Make sure every active branch includes it.

### Use me locally for bounded audits

Best use of this local audit session:

1. Give me a base and head, such as `origin/main...origin/dev`.
2. Ask for "blockers only" or "blockers plus maintainability".
3. Ask me to write a markdown report, not to fix everything.
4. Convert the report into a short ticket list.
5. Give the implementation agent one ticket at a time.

Good prompt:

```text
Audit origin/main...origin/dev for merge blockers only.
Prioritize distributed-state bugs, transaction/locking issues, idempotency, resource leaks, security boundaries, and missing tests.
Write findings to docs/audits/YYYY-MM-DD.md.
Do not change production code.
Separate blockers from follow-ups.
```

### Use the developer agent in smaller slices

Bad prompt:

```text
Complete backend runtime and dashboard wiring.
```

Better prompt:

```text
Implement only worker execution cleanup after post-start failures.
Do not refactor unrelated classes.
Do not add new interfaces.
Add one regression test proving a started execution is cancelled if publishStarted throws.
Run mvn test and git diff --check.
Stop after this fix.
```

### Stop the review loop

Recommended loop:

1. Implementation agent fixes a small ticket.
2. It runs local tests.
3. You or I review the diff locally.
4. Repeat locally until the ticket list is done.
5. Push once.
6. Ask GitHub Codex for one final review.
7. Only fix final P1/P2 comments that are still valid on the latest head.

Avoid:

- pushing after each micro-fix
- asking `@codex review` repeatedly while the branch is still in flux
- letting every new suggestion expand the task scope
- asking the implementation agent to "also clean up anything you notice"

### Credit-saving defaults

Use cheap/local checks before AI:

- `git diff --check`
- `mvn test`
- `npm run build`
- `npm run test:e2e`
- `docker compose config --quiet`
- `rg` for targeted code searches

Use AI where it has leverage:

- tracing cross-file state transitions
- finding missing failure-mode tests
- explaining tradeoffs
- turning review findings into small tickets
- writing focused regression tests

Do not spend AI cycles on:

- formatting
- simple whitespace failures
- asking the same PR reviewer to re-read nearly the same branch
- large vague prompts that invite broad refactors

## Suggested Ticket List

Fix before merge:

1. Stop/cancel started containers when post-start metadata or lifecycle publication fails.
2. Define and fix failure/lost semantics after `CANCEL_REQUESTED`, especially when retries remain.
3. Retry another worker when durable assignment returns `WORKER_NOT_AVAILABLE`.
4. Always attempt Docker container cleanup even if log copying fails.
5. Remove trailing whitespace and rerun `git diff --check`.

Follow-up after merge:

1. Add real DB-backed repository tests for lifecycle, placement, cancellation, recovery, and scheduler SQL.
2. Remove silent demo-data fallback from authenticated dashboard views.
3. Document Docker execution trust boundaries and add image/command policy before any shared deployment.
4. Bring `AGENTS.md` onto `dev`.
5. Review interface proliferation in a dedicated cleanup pass, not inside this runtime PR.

