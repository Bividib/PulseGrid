# PulseGrid final completion implementation handoff

**Date:** 2026-07-13 17:18 Europe/London
**Publication:** `dev` to `main` draft pull request
**Authority:** `IMPLEMENTATION.md` plus `PULSEGRID_FINAL_COMPLETION_AUDIT_AND_ACTION_PLAN.md`

## Completion statement

The P0 distributed-runtime blocker is fixed and the rebuilt Compose stack is functional: all five workers remained running with restart count zero, the control plane became healthy, and a newly submitted `alpine:3.20` job succeeded with its expected stdout available. The main backend/frontend automated gates pass.

The repository does **not yet satisfy the complete final Definition of Done**. Real Google/GitHub consent, the live broker/worker/retry/realtime disruption exercises, production-scale query-plan sampling, and the final manual release matrix remain unproved. Transition metrics, automated desktop/mobile accessibility, and a dedicated non-mocked two-user full-stack Playwright suite are now implemented and passing.

No commit, push, migration rewrite, provider-console change, or credential rotation was performed. No secret value is recorded in this document.

## Implemented changes by work package

### A — distributed runtime

- `DockerJobExecutor` now has one unambiguous injectable production constructor.
- `DockerJobExecutorWiringTest` starts the worker Spring context and resolves the executor.
- Worker and control-plane publisher `JmsTemplate` instances use a primary `CachingConnectionFactory`; listener containers retain their dedicated raw factory. This fixed the heartbeat-created JMS connection leak that caused API instability.
- Both backend Dockerfiles use a BuildKit Maven cache mount.
- Live rebuilt proof: five workers showed `running`, restart count `0` before and after 25 seconds; control health returned HTTP 200; a safe job reached `SUCCEEDED`; bounded stdout contained the expected line.
- Queued/scheduled cancellation and a second job cancelled from `RUNNING` both reached `CANCELLED`. The running probe also proved terminal cleanup after the PostgreSQL attempt-start correction.

### B — auth, OAuth, privacy, and errors

- Registration requires a nonblank 8–72 character password.
- Logout uses Spring Security's logout handler.
- Profile updates save the new authentication through the shared JDBC-session security-context repository.
- Settings validation rejects null mode, invalid timeout/retry bounds, missing required region, and unknown region.
- OAuth subject/email resolution validates provider-shaped data and uses idempotent conflict-aware create/link operations; missing subject and unverified/missing email paths fail safely.
- Request correlation is established at the HTTP boundary, returned as `requestId`, and used for server-side unexpected-exception logging.
- One recursive allowlist sanitizer now bounds UI event/activity/realtime payload depth, entries, lists, and text. Numeric and boolean public values preserve their JSON types.
- Attempt responses no longer expose lease/fencing data or raw stored failure text; they return a fixed actionable `failureSummary`.
- Tracked scan result: zero private-key files and zero suspicious nonblank OAuth-secret assignment files.

### C — read models and API semantics

- Operational search/activity SQL and assembly moved out of the controller into an operational read service; the controller is thin.
- Job status, page, size, priority, date, and sort inputs are validated; offset arithmetic uses `long`/checked multiplication and stable ID tie-breakers.
- Cluster recent jobs filter the actual attempt `cluster_id`, not a preferred region.
- Worker projections deliberately omit running-job IDs/names, preventing cross-owner linkage.
- Log paths are lexically and real-path contained beneath the artifact root. Reads are capped at 1 MiB, 500 lines, and 4096 characters per line; host paths are never returned.
- New focused tests cover invalid/injected job-list inputs, large offset arithmetic, log traversal, explicit missing artifacts, line-count bounds, and enormous-line truncation.
- The attempt-start SQL explicitly casts the bound start timestamp before adding the timeout interval. This fixes the PostgreSQL type-inference failure discovered during the live running-cancellation probe.
- Attempt frontend contracts were aligned with backend `stdoutAvailable`, `stderrAvailable`, and `artifactAvailable` names.

### D — frontend correctness

- Failed CSRF acquisition clears the cached promise so the next mutation can recover.
- Terminal 401/logout cancels and clears cached private data; logout cleanup runs in `finally`.
- Realtime event-ID deduplication is bounded to 500 entries while REST refetch remains authoritative.
- Auth forms prevent duplicate submission and show field/form errors.
- OAuth example flags default off when credentials are blank.

### E — scheduler policies

- Existing FIFO/best-fit/least-loaded defaults and additional deterministic policies remain.
- `PULSEGRID_SCHEDULER_PRIORITY_AGING_INTERVAL_SECONDS` is documented/configurable and must be strictly positive at startup.
- Dense scheduler configuration and its tests were formatted; unknown policy IDs still fail startup.

### F — observability, failures, and documentation

- PostgreSQL snapshot gauges now include queued/running/retrying/dead-letter state, pending and oldest outbox age, fresh/stale workers, active allocations, and metric snapshot age.
- Refresh failures retain the last good snapshot and log once until recovery instead of terminating scheduled work or flooding logs.
- Prometheus remains opt-in and metrics use no identifier/free-form labels.
- `README.md`, `architecture.md`, `failure-modes.md`, `scaling-notes.md`, and `scheduling-policies.md` now document setup, OAuth callbacks, policy fallbacks, trusted Docker boundary, lifecycle verification, metrics, safe local disruptions, cleanup, consistency, and scaling limits.
- The unused `PULSEGRID_FAILURE_SIMULATION_ENABLED` example flag was removed rather than advertising behavior that did not exist. Failure exercises use explicit local Compose commands and existing database-backed tests; no public chaos endpoint was added.

## Verification record

| Time (Europe/London) | Command/check | Result |
|---|---|---|
| 17:03–17:14 | `mvn -q test` | Pass; 143 tests across 48 Surefire reports, 0 failures/errors/skips; Testcontainers proved Flyway clean V1–V4 and V2→V4 upgrade |
| 17:12 | `mvn -q -DskipTests package` | Pass after stopping a stale local worker JVM that held the Windows jar open |
| 17:07 and 17:12 | `npm run build` | Pass; TypeScript and Vite production build |
| 17:07 | `npm run test:e2e` | Pass; 8 desktop/mobile Playwright executions |
| 17:14–17:17 | `docker compose up --build -d` | Pass; backend/frontend rebuilt from current source |
| 17:15–17:16 | worker restart sampling | Pass; all five workers `running`, restart count unchanged at `0` |
| 17:16 | `/actuator/health` | Pass; HTTP 200 after cold startup |
| 17:17 | authenticated live success job | Pass; `SUCCEEDED`, stdout available, expected line present |
| 17:18 | authenticated cancellation probe | First probe exposed a PostgreSQL timestamp/interval type-inference defect in attempt-start processing |
| 17:20 | focused attempt-lifecycle test and rebuilt control plane | Pass; explicit `timestamptz` cast deployed |
| 17:21 | authenticated running cancellation | Pass; `RUNNING` → `CANCELLED`; zero matching critical control-plane errors afterward |
| 17:23 | focused job-query/runtime-reader tests | Pass; 6 new cases |
| 17:18 | `git diff --check` | Pass; only Windows line-ending warnings |
| 17:18 | `docker compose config --quiet` | Pass |
| 17:18 | tracked credential scan | Pass for private-key headers and nonblank OAuth secret assignments |
| 18:53–19:00 | `mvn test` | Pass; 165 tests, 0 failures/errors, 1 conditional Windows symlink skip |
| 18:51 | `npm run build` | Pass; TypeScript and Vite production build |
| 18:52–18:54 | `npm run test:e2e` | Pass; 22 desktop/mobile Playwright executions |
| 19:10–19:14 | `pulsegrid.ps1 restart` and `pulsegrid.ps1 status` | Pass; current source rebuilt, PostgreSQL/Solace reprovisioned, control plane, frontend, and all five workers running |
| 19:14 | `/actuator/health` and rebuilt browser logout smoke | Pass; health `UP`, `#/jobs` changed immediately to `#/signin`, and the protected shell was removed without refresh |
| 19:08 | `git diff --check`, `docker compose config --quiet`, and publishable-tree private-key scan | Pass; line-ending conversion warnings only and no private-key markers |
| 19:18 | PostgreSQL `EXPLAIN (ANALYZE, BUFFERS)` for owner-scoped exact-cluster count/page queries | Pass; representative local queries completed in under 1 ms with three shared-buffer hits; sequential scans are appropriate for the 14-row fixture and do not justify a speculative index migration |
| 19:41–19:45 | final `pulsegrid.ps1 restart`, Solace bootstrap, status, health, and browser logout smoke | Pass; the final source including accessibility changes was rebuilt, all seven JVM/frontend processes run, PostgreSQL is healthy, Solace provisioning completed through a temporary no-bind-mount fallback after a Docker Desktop host-mount race, health is `UP`, frontend is HTTP 200, and logout again changed `#/jobs` immediately to `#/signin` |

The live stack remains running. Cold control-plane startup took roughly 72 seconds in the resource-constrained local Docker Desktop environment; health checks should allow for this.

## Follow-up completion audit

The bounded follow-up audit closed additional automated gaps without changing migrations or the canonical one-cluster-per-region model:

- PostgreSQL/Testcontainers now proves six concurrent first GitHub callbacks resolve to exactly one user, one provider identity, and one settings row.
- PostgreSQL-backed read-model coverage proves cluster job lists use the current attempt's exact `cluster_id`, ignore a misleading preferred region, and exclude another owner's jobs.
- `clusters.region` remains unique because `IMPLEMENTATION.md` explicitly requires it; the predecessor audit's suggested “two clusters in one region” fixture conflicts with that canonical contract.
- Job list/detail `lastError` and attempt failures now use stable public summaries. Durable exception text, bearer values, and host paths are never returned.
- Log tests now cover the final 1 MiB read window and a real symlink escape on platforms that permit symlink creation.
- Profile update coverage verifies the replacement principal is saved through `SecurityContextRepository`, not only placed in the thread-local context.
- Low-cardinality counters/timers now cover scheduler decisions, placement, cancellation, lifecycle/recovery, retries/dead letters, outbox publishing, realtime delivery/lag/sessions, and worker execution results/duration. Policy tags are allowlisted; IDs, users, paths, destinations, and exception text are forbidden as tags.
- Google OpenID Connect and GitHub OAuth now use protocol-appropriate application principals. Google no longer fails by casting `DefaultOidcUser`, and nullable GitHub profile fields no longer fail immutable attribute copying.
- Browser OAuth failures use the explicit safe `/error` mapping and branded sign-in messages rather than Spring's Whitelabel response; API error dispatches retain the shared JSON envelope and request ID.
- Logout and terminal 401 handling keep the observed identity query attached while cancelling and removing private data. Protected routing now leaves `#/jobs` immediately without requiring a page refresh, including when the logout request itself fails.
- Frontend regression coverage now includes transient CSRF recovery, terminal private-query 401, failed logout cleanup, and A-to-B cache isolation at desktop and mobile sizes.
- Every major public and protected route now has desktop/mobile axe coverage for serious and critical WCAG violations. The audit corrected narrow-width shell control names, search listbox naming, muted/status/shortcut contrast, and Activity dialog semantics.
- Search and Activity overlays now provide explicit dialog names, bounded keyboard focus, Escape close, initial focus, appropriate outside/backdrop close, and trigger-focus restoration.
- A separate `playwright.live.config.ts` project runs only against the live `pulsegrid.ps1` stack. It registers unique users A and B through the UI, submits a safe `alpine:3.20` job through the UI, proves `SUCCEEDED` plus stdout/log visibility, and proves user B cannot discover, read, cancel, search for, or receive activity for user A's job. It uses no API mocks and no external OAuth.
- The live suite cancels only its uniquely tagged nonterminal work and logs out both sessions. Because PulseGrid intentionally has no destructive user/job deletion API, successful uniquely named users/jobs remain as durable audit records rather than being removed through database shortcuts.

Follow-up verification:

- Focused control-plane suite: pass, including sanitization, bounded logs, profile session persistence, and transition-meter tests.
- PostgreSQL release-boundary integration suite: pass after allowing two minutes for cold Postgres startup on constrained Docker Desktop.
- Metrics-focused control-plane/worker suite: 39 tests passed, 0 failures/errors/skips.
- Control-plane and worker test compilation: pass.
- `git diff --check`: pass, line-ending conversion warnings only.
- `npm run build`: pass after accessibility and live-suite changes.
- `npm run test:e2e`: 28 desktop/mobile executions passed, including route-wide axe and overlay keyboard coverage.
- `npm run test:e2e:live`: 1 non-mocked live lifecycle/ownership test passed in 51.5 seconds against the running stack.

## Remaining release work

1. Run and record the documented worker-loss, broker-outage/recovery, timeout, retry/dead-letter, missing-artifact, and realtime-disconnect exercises. Running cancellation is already proved.
2. Repeat owner/exact-cluster query-plan sampling with production-like cardinality before a scaled deployment. The current 14-row local fixture executes both representative plans in under 1 ms, so no evidence currently justifies a speculative index migration.
3. Complete the remaining user-operated release matrix against the final rebuilt source. The automated clean rebuild now includes the accessibility changes; process status, health, Solace provisioning, and rebuilt-browser logout smoke are complete.

## User-only/manual actions

1. Configure Google callback `http://localhost:5173/login/oauth2/code/google` and GitHub callback `http://localhost:5173/login/oauth2/code/github` in dedicated provider apps.
2. Complete one real consent/MFA login per enabled provider; report only pass/failure, never credentials.
3. Rotate any credential ever committed, pasted, logged, or shared outside the ignored local environment.
4. Identify the ignored local PEM/key from the earlier handoff and revoke/delete or move it to a proper secret store without displaying it.
5. Keep Docker Desktop available and approve the deliberate local worker/broker interruptions for the remaining recovery matrix.
6. Before non-loopback exposure, decide HTTPS origin, secure cookies, allowed origins, registration policy, image allowlist, artifact retention, and trusted submitters. Docker-socket execution is not an untrusted multi-tenant sandbox.

## Repository state

- Publication branch: `dev`, based on `main` before the final implementation commit.
- Publication target: draft pull request from `dev` to `main`; authoritative commit and PR metadata live in GitHub.
- Scope: the predecessor implementation, OAuth/logout corrections, completion audit work, accessibility coverage, and live full-stack test gate are one reviewed delivery unit.
- Database migrations: append-only V1–V5; V5 widens the Spring Session principal-name column without rewriting applied migration history.
- Secrets: no secret values were added to this handoff.
