# PulseGrid final completion audit and action plan

**Audience:** final implementation/review agent

**Audit date:** 2026-07-13

**Repository baseline:** `origin/main` at `3bf4b7245f8bbcc5bb92d6144518e299fc49f5e5`; the audited implementation is currently an uncommitted working tree on `codex/final-ui-backend-wiring`

**Canonical product source:** `IMPLEMENTATION.md`

**Predecessor plan:** `docs/PULSEGRID_FINAL_UI_BACKEND_WIRING_PLAN.md`

**Implementation report reviewed:** `docs/PULSEGRID_IMPLEMENTATION_AND_OAUTH_AUDIT_HANDOFF.md`

**Purpose:** finish, harden, and prove the implementation already present in the working tree. This document is the authoritative remaining-work plan. It does not replace the product and architecture decisions in `IMPLEMENTATION.md`.

---

## 1. Executive assessment

The implementation is substantial and generally follows the intended architecture: authentication and owner scoping exist, the UI has been decomposed and wired to real contracts, V3/V4 migrations exist, additional scheduler policies exist, and current builds/tests pass. It is **not ready to close or merge**.

The principal release blocker is a live runtime regression: every worker container repeatedly exits because Spring cannot construct `DockerJobExecutor`. The current tests do not start the worker application context, so Maven is green while distributed execution is unavailable.

Other high-risk gaps remain around persisted profile authentication, validation, OAuth account-link races, recursive secret redaction, frontend private-cache clearing, and owner/privacy integration coverage. Canonical Milestone 15 is incomplete: the current metrics are only a small state snapshot, safe failure simulation is not implemented, the documentation is too brief for a fresh-agent runbook, and the full lifecycle/recovery test matrix is absent.

Do not describe the project as complete until every P0/P1 item and every final acceptance gate in this document passes.

### 1.1 Verification evidence from this audit

| Check | Result | Interpretation |
|---|---|---|
| `git diff --check` | Pass (line-ending warnings only) | No whitespace error detected |
| `docker compose config --quiet` | Pass | Compose parses successfully |
| `npm run build` | Pass | TypeScript/Vite production build succeeds |
| `npm run test:e2e` | Pass, 8 executions | Only four mocked scenarios across desktop/mobile; not sufficient system proof |
| `mvn -q test` from `backend` | Pass, exit 0 | Unit/repository/migration tests pass; worker application wiring is not covered |
| Live landing/sign-in browser smoke | Pass | Public/auth surfaces render and OAuth controls reflect runtime options |
| Live Compose workers | **Fail** | All five workers restart; `DockerJobExecutor` has no unambiguous injectable constructor |

The successful checks are a useful baseline, not an acceptance waiver for untested behavior.

---

## 2. Authority and execution guardrails

Read, in order, before editing:

1. `.agents/AGENTS.md`;
2. `IMPLEMENTATION.md`, especially Milestones 13–15;
3. this document;
4. `docs/PULSEGRID_FINAL_UI_BACKEND_WIRING_PLAN.md` for detailed contracts;
5. `docs/PULSEGRID_IMPLEMENTATION_AND_OAUTH_AUDIT_HANDOFF.md` for historical implementation claims;
6. only the files and directly related tests named by the current work package.

Rules:

- Preserve the existing dirty working tree. Do not reset, restore, or replace unrelated changes.
- Use `origin/main` only as the historical comparison baseline; do not assume the current working tree is committed.
- Never print, copy into documentation, commit, or invent OAuth credentials, cookies, PEM contents, database passwords, or tokens.
- Do not edit V1–V4 migrations. Add V5 only if a proven schema correction is required; none is currently expected.
- Keep PostgreSQL authoritative and WebSocket messages advisory.
- Keep controllers thin and persistence in repository/read-model boundaries.
- Do not add new frameworks, a new state manager, an admin role, a public chaos endpoint, or new services.
- Do not weaken CSRF, ownership checks, image validation, origin checks, or error redaction to make a test pass.
- Preserve `404`, not `403`, for another user's job resources.
- Prefer a focused fix and regression test over broad restructuring. Format files that are touched; do not mechanically rewrite unrelated files.
- Execute work packages in order. Stop advancing when a package gate fails.
- Do not commit, push, rotate credentials, or change provider-console configuration unless the user separately authorizes that action.

---

## 3. Audited findings and disposition

### P0 — release blocker

#### P0.1 Worker application cannot start

**Evidence:** `backend/worker-agent/src/main/java/com/pulsegrid/worker/executor/DockerJobExecutor.java` declares two constructors and neither is selected for injection. Live containers fail with `No default constructor found` and continuously restart.

**Required correction:** expose one unambiguous production constructor. Prefer a single constructor accepting `DockerClient`, `Clock`, and the configured image-pattern value. If a test convenience constructor is genuinely needed, use a named test factory or make injection explicit without creating ambiguous production wiring.

**Required regression proof:**

- add a worker Spring wiring/context test that creates `DockerJobExecutor` with representative properties and mocked external dependencies;
- rebuild worker images;
- prove all five workers stay up without increasing restart counts for at least two heartbeat/freshness windows;
- prove the control plane sees fresh workers;
- submit a safe allowed-image job and observe a terminal lifecycle state.

No later work package is accepted until this is fixed.

### P1 — security, correctness, or cross-user risk

#### P1.1 Registration accepts a null password through validation

`AuthController.RegisterRequest.password` has `@Size` but not `@NotBlank`/`@NotNull`; Bean Validation permits null and encoding can fail as a 500. Require a nonblank 8–72 character password and return the shared field-error envelope.

#### P1.2 Profile changes are not guaranteed to persist into the JDBC-backed security context

`UserSettingsController.profile` replaces only `SecurityContextHolder` authentication. Save the updated context through the configured `SecurityContextRepository`/session path so the next request and browser refresh return the new display name/avatar. Centralize this behavior with the existing authentication/session service rather than duplicating session mechanics in a controller.

#### P1.3 Settings request validation is incomplete

`PUT /api/settings` lacks a validated request DTO. A null region mode can reach `.name()` and cause a 500. Introduce an API request record with `@NotNull`, bounded timeout/retry constraints, and cross-field validation for `REQUIRE`. Map it into the service/domain type. Invalid or unknown values must produce stable 400 errors with field details where applicable.

#### P1.4 OAuth first-login/linking is race-prone and subject validation is weak

`OAuthAccountService` performs lookup/create/link operations without recovery from concurrent unique-key races. Make resolution transactional and idempotent: on a unique conflict, re-read by provider+subject and verified normalized email, then either return the same account or reject a real conflict safely. Never silently relink an existing provider identity.

`VerifiedEmailOAuth2UserService` must reject a missing/blank provider subject rather than converting it to the string `"null"`. Provider/API errors must become a safe OAuth failure redirect without returning upstream payloads or tokens. Keep the verified-email requirement.

#### P1.5 UI/event redaction is shallow and failure messages are not bounded

`JdbcJobRuntimeReader` and `UiProjectionService` remove only two exact top-level keys. `OperationalQueryController` applies a top-level name heuristic. Nested maps/lists and arbitrary `failureReason`/`reason` strings can still expose secrets, paths, stack traces, or excessive content.

Create one focused UI-sanitization policy used by job events, activity, and realtime projections. It must:

- prefer an allowlist per public event type;
- recursively handle maps/lists with bounded depth, element count, key count, and string length;
- omit token, secret, password, credential, authorization, cookie, session, fencing, generation, and filesystem-path data at any nesting level;
- convert internal exceptions/failure strings into a bounded safe summary;
- never mutate the durable source payload;
- have tests with nested mixed-case keys, arrays, paths, long strings, exception text, and normal allowed fields.

Review attempt DTOs too: expose only user-actionable failure summaries. Do not expose internal lease/fencing fields merely because they exist in the database.

#### P1.6 Frontend private query data can survive logout/session expiry

`AuthProvider` sets only the current-user query to null on 401. Logout clears the cache only after a successful request. This can leave one user's jobs/details in memory when a different user signs in.

Define which query keys are public and private. On any terminal 401 and on logout, cancel in-flight private queries and remove all private cached data. Perform local logout cleanup in `finally`, even if the network request fails. Do not create a retry loop where clearing auth triggers repeated `/me` calls. Add a two-user regression test that proves user A's cached names/details never appear for user B.

### P2 — API semantics, maintainability, and resilience

#### P2.1 Operational controller owns SQL and projection logic

`OperationalQueryController` directly uses `NamedParameterJdbcTemplate`, inline SQL, sanitization, escaping, and response assembly. Extract search/activity reads into cohesive repository/read-model and service boundaries. Keep request validation and response mapping in the controller. Move SQL into the existing SQL resource convention. Avoid speculative interfaces when there is one implementation.

#### P2.2 Job-list validation and offset arithmetic are incomplete

Validate every requested status against the canonical enum, reject duplicates/unsupported values consistently, cap page to a documented maximum or compute offsets safely with `long`/checked arithmetic, and retain the stable ID tie-breaker. Add tests for negative/oversized pages, overflow, invalid status, and sort injection attempts.

#### P2.3 Cluster recent jobs are not guaranteed to mean jobs actually placed on that cluster

The current region-based expression can include jobs that merely preferred the region. Query by the current/latest relevant attempt's exact `cluster_id`. Document whether terminal and active jobs are included, use a stable ordering, and test two clusters in the same region.

#### P2.4 Worker running-job link is incomplete

Shared worker capacity/status is public to authenticated users, but a running job link/name may be returned only when the current principal owns that job. Add an owner-aware projection or explicitly return no job link. Never reveal another user's job ID/name. Add owner and non-owner tests.

#### P2.5 Log containment and bounds need hardening

Normalize and validate an artifact path against the configured root before any existence/read operation. Reject traversal/symlink escape safely. Retain maximum line bounds and also bound bytes/line length so one enormous line or file cannot create an unbounded response or scan. Missing artifacts remain an explicit unavailable response; never return a host path.

#### P2.6 Error envelopes and request correlation are unfinished

Populate `requestId` from an existing correlation value or generate one at the HTTP boundary and return it consistently. Map validation, malformed JSON/enums, auth failures, conflicts, not-found, and unexpected failures to the shared safe envelope. Log the full unexpected exception server-side with the request ID; never return it to the browser.

#### P2.7 CSRF token acquisition can become permanently poisoned in the browser

If the cached CSRF promise rejects, clear it before rethrowing so a transient failure can recover. Keep one in-flight request on success and invalidate/refetch when the server/session rotates the token.

### P3 — completion and quality gaps

- Current OAuth forms lack complete pending/duplicate-submit prevention and field-level server errors.
- Realtime handling lacks the planned bounded event-ID deduplication cache.
- Search/activity overlays need complete keyboard focus, Escape, restoration, and dialog/menu semantics.
- The old dashboard/public Playwright suites were removed; their create/navigation/password/reveal/registration assertions are not all represented in the new four-scenario suite.
- Several new Java files are compressed into one-line methods/classes. Format touched files and split dense logic into readable cohesive methods.
- `.env.example` enables both OAuth providers with blank credentials, so a normal copy can fail startup. Example defaults must be disabled.
- Metrics cover only five database state gauges and do not satisfy Milestone 15.
- The failure-simulation flag exists but no safe simulation mechanism was found.
- `README.md` ends with a stale “project skeleton” statement and does not provide complete auth/OAuth, metrics, failure, lifecycle, or verification guidance. The small architecture/failure/scaling/policy documents do not yet let a fresh agent reproduce the system behavior.

---

## 4. Work package A — restore distributed runtime

1. Fix `DockerJobExecutor` constructor injection without altering execution semantics.
2. Add a worker wiring regression test that would fail on the current code.
3. Ensure the image allowlist remains enforced identically at admission and execution.
4. Rebuild only the required backend/worker images first; do not rely on stale containers.
5. Start the full stack and inspect worker restart counts, worker heartbeats, control-plane health, and logs.
6. Run one allowed job through admission, routing, placement, Docker execution, event projection, and terminal state. Confirm artifact/log availability.
7. Run cancellation or timeout once to ensure the executor fix did not break terminal cleanup/capacity release.

**Gate A:** Maven tests pass; all workers remain stable; workers become fresh/eligible; an actual job reaches a truthful terminal state; no orphan execution container or allocation remains.

---

## 5. Work package B — close auth, session, OAuth, and privacy defects

Implement P1.1–P1.5 and P2.6 with focused boundaries.

Required automated cases:

1. register, login, `/me`, logout, refresh, and expired-session behavior using PostgreSQL-backed sessions;
2. missing/null/blank/too-short password and malformed requests return 400, never 500;
3. profile changes survive a subsequent request and session reload;
4. settings null enum, invalid cross-field combination, unknown region, and upper/lower bounds;
5. local account plus verified OAuth email links exactly once;
6. concurrent first OAuth callbacks resolve idempotently or return a safe conflict;
7. missing subject, unverified email, provider failure, and duplicate provider identity are safely rejected;
8. CSRF required for every unsafe browser mutation, including logout/profile/settings/cancel/submit;
9. user B receives 404 and no body data for every user-A job path;
10. nested event/activity/realtime secret fixtures are redacted and bounded;
11. WebSocket authentication, allowed origin, ownership filtering, reconnect, and session expiry;
12. tracked files contain no actual credentials/private keys. Environment-variable placeholders are permitted.

Use Testcontainers for session/constraint/concurrency behavior that H2 or mocks cannot prove. Do not call real OAuth providers in automated tests; use provider-shaped fixtures and mocked upstream responses.

**Gate B:** all cases pass; API errors share one safe schema; no cross-user identifier/content leak is observed; no secret or internal exception text reaches REST/WebSocket output.

---

## 6. Work package C — correct read models and preserve architecture

1. Extract operational search/activity persistence from the controller.
2. Implement status/page/offset validation and stable pagination tests.
3. Correct cluster recent-job semantics to exact cluster placement.
4. Implement owner-only worker running-job linkage, or deliberately omit the link and align frontend copy. The preferred completion is an owner-only link because the predecessor plan specifies it.
5. Harden artifact path containment and response bounds.
6. Remove public attempt/event fields that do not support a user action or explanation.
7. Apply `Locale.ROOT` to case normalization and bound all search/activity limit parameters.
8. Review query plans/index use for the new owner filters and exact-cluster query using representative data. Add an index only through a new migration if evidence shows it is required.

**Gate C:** repository/read-model integration tests pass against PostgreSQL; controllers contain no SQL; two clusters in one region and two users cannot contaminate one another's projections; pagination is deterministic.

---

## 7. Work package D — frontend correctness and accessibility

1. Implement complete private-cache eviction on 401/logout and CSRF retry recovery.
2. Disable auth/profile/settings/submit/cancel controls while their mutation is pending and prevent duplicate submissions.
3. Map field errors to the corresponding controls; use a safe form-level fallback for non-field errors.
4. Add bounded realtime event-ID deduplication while keeping REST invalidation/refetch authoritative.
5. Complete focus management for search/activity overlays: initial focus, Tab order, Escape, accessible name/role, outside close where appropriate, and focus restoration.
6. Preserve route-level loading, empty, error, and not-found states. Never reintroduce demos or fabricated health.
7. Restore the meaningful coverage removed with the old tests: operational navigation, create submission, auth page navigation, password reveal, registration, and responsive layouts.
8. Add focused tests for transient CSRF failure, failed logout, 401 during a private query, and A-to-B account switching.
9. Run Axe on every major public/protected route at desktop and mobile sizes. Fix serious/critical violations and manually verify keyboard-only navigation, visible focus, overflow, touch targets, and reduced motion.

**Gate D:** frontend build/tests pass; no duplicate mutation is possible; no private cache survives account change; all visible controls are real, honestly disabled, or absent; key routes pass automated and manual accessibility checks.

---

## 8. Work package E — scheduler-policy finish and decision visibility

The policy algorithms exist, but acceptance requires explanation and operational proof.

1. Preserve FIFO, best-fit cluster, and least-loaded worker as defaults.
2. Keep priority-aging, shortest-job-first, least-slack, best-fit local, and spread deterministic.
3. Validate policy configuration at startup, including strictly positive aging intervals and documented missing-estimate/deadline fallbacks.
4. Record/log bounded decision context sufficient to explain selection: active policy, candidate count, selected target, and non-sensitive score/reason. Do not use job/user/attempt IDs as metric labels.
5. Format the compressed policy/config classes that are touched.
6. Retain deterministic tests proving policy switching changes order/placement and that FIFO/missing-estimate fallbacks remain stable.

**Gate E:** Milestone 14 acceptance in `IMPLEMENTATION.md` is demonstrably satisfied and policy metadata shown in the UI matches actual startup configuration.

---

## 9. Work package F — complete canonical Milestone 15

### 9.1 Bounded observability

Instrument behavior at the service transition where it occurs, not by repeatedly querying every table when a counter/timer is appropriate. Names may follow existing Micrometer conventions, but cover:

- queue depth by bounded status/region dimensions;
- scheduler cycles/decisions by policy and outcome;
- cluster and worker placement attempts/rejections by bounded reason;
- running attempt count and execution duration/result;
- worker freshness/status and capacity snapshot age;
- cancellation requested/completed/failed;
- retry scheduled/exhausted and dead-letter totals;
- outbox pending count, oldest pending age, publish success/failure, and attempts;
- realtime active sessions, delivery failures, reconnect-relevant projection lag;
- bounded API latency/error metrics through framework-supported HTTP observations.

Never label metrics by user ID, email, job ID/name, attempt ID, worker ID, raw image, command, exception message, or request path containing IDs. Region, policy, fixed result, event type, and fixed rejection-reason labels are acceptable only where cardinality is demonstrably bounded.

Make Prometheus exposure opt-in as designed, keep health available, and handle transient metric-refresh failures without terminating a scheduler or flooding logs. Add meter tests asserting names, tags, increments, and cardinality rules.

### 9.2 Safe failure simulation

Provide reproducible failure scenarios without an unauthenticated/public chaos API. Prefer test/dev-only configuration hooks plus documented Compose commands. All hooks must default off and fail startup if enabled outside an explicitly local/test profile.

Cover at least:

1. worker process loss and heartbeat expiry;
2. broker outage/outbox retry then recovery;
3. executor nonzero exit;
4. execution timeout;
5. cancellation race;
6. placement rejection/insufficient capacity;
7. retry backoff and exhaustion/dead letter;
8. duplicate/stale lifecycle messages;
9. missing artifact/log;
10. WebSocket disconnect followed by REST recovery.

Each scenario needs prerequisites, exact command/test, expected database/API/metric state, cleanup, and idempotent rerun behavior. Never require a real secret or destructive host operation.

### 9.3 Database-backed and full-stack proof

Add the narrowest tests that exercise the real boundary:

- Flyway clean install and V2-to-V4 upgrade;
- auth/session/profile/settings persistence and unique-key races;
- owner-scoped list/detail/attempt/event/log/cancel/search/activity/realtime reads;
- stable filters/sorts/pages and exact cluster/worker projections;
- outbox claim/publish retry, lifecycle idempotency, recovery, lease/fencing, retry/dead-letter, and allocation release;
- full safe job lifecycle through the Compose stack;
- browser reconnect and two-user isolation.

Mocked Playwright tests remain useful for visual/error states, but at least one dedicated full-stack suite must use the live control plane and PostgreSQL. Isolate its data, avoid external OAuth, and make cleanup repeatable.

### 9.4 Documentation completion

Update `README.md` and the focused docs so a fresh agent can:

- install prerequisites and select an existing Java 21 path;
- copy `.env.example` without breaking startup;
- start, verify, stop, and reset the local stack safely;
- register/login and optionally configure each OAuth provider;
- understand the exact callback URI and Vite proxy/public origin behavior;
- submit a safe example job and observe its full lifecycle/logs;
- select scheduler policies and understand fallbacks;
- enable/scrape metrics and interpret the principal meters;
- reproduce and clean up every supported failure scenario;
- understand event delivery, ownership, CSRF, session, redaction, Docker-socket trust, artifact durability, and scaling limits;
- run the complete verification suite.

Expand `docs/architecture.md`, `docs/failure-modes.md`, `docs/scaling-notes.md`, and `docs/scheduling-policies.md` where they are currently only summaries. Correct the stale README statement that the workspace is merely a skeleton. Do not duplicate secrets or claim production-grade sandboxing/high availability.

**Gate F:** metrics explain the listed behavior; failure scenarios are reproducible; a fresh-agent runbook is complete; canonical Milestone 15 acceptance passes.

---

## 10. Work package G — final regression and release acceptance

Run from a cleanly rebuilt local stack, not only from already-running containers.

```powershell
# Backend
cd C:\Projects\PulseGrid\backend
$env:JAVA_HOME='C:\Program Files\Java\jdk-21'
$env:Path="$env:JAVA_HOME\bin;$env:Path"
mvn test
mvn -DskipTests package

# Frontend
cd C:\Projects\PulseGrid\frontend
npm ci
npm run build
npm run test:e2e

# Repository
cd C:\Projects\PulseGrid
git diff --check
docker compose config --quiet
docker compose down
docker compose up --build -d
docker compose ps
```

If the exact Java directory differs, discover the installed Java 21 path; do not create or document a nonexistent version-specific path.

Final manual/full-stack matrix:

1. landing and auth routes work at desktop and mobile widths;
2. register, login, refresh, profile/settings persistence, logout, and re-login work;
3. OAuth controls are hidden when disabled and each configured provider completes a real callback when the user supplies provider access;
4. all five workers remain stable and fresh;
5. submit an allowed safe job and observe queued → routed → assigned → running → terminal state;
6. list filters, pagination, search, activity, cluster, worker, history, detail tabs, events, and logs show truthful data;
7. cancel a queued job and a running job;
8. retry/dead-letter and timeout scenarios show correct state and metrics;
9. stop/restart a worker and the broker; recovery is idempotent and documented;
10. disconnect realtime and prove REST snapshot recovery;
11. user B cannot discover or view user A's job through any REST, search, activity, worker, log, cancel, or WebSocket path;
12. logout/session expiry clears all private UI state;
13. invalid/malicious nested event data is bounded and sanitized;
14. no serious/critical Axe violation, horizontal overflow, keyboard trap, or invisible focus remains;
15. Prometheus endpoint behavior matches the enabled/disabled configuration;
16. tracked-secret scan finds placeholders/config references only, not credential values or private keys;
17. application and container logs contain no unexpected stack traces, restart loops, secret values, or persistent error storms.

Record command, timestamp, result, and any unavailable external step in the final handoff. Never convert an unrun step into “pass.”

### Final Definition of Done

- [ ] Every P0 and P1 finding is fixed with a regression test.
- [ ] Every P2 finding is fixed or an explicit user-approved deferral is recorded.
- [ ] Work packages A–G pass in order.
- [ ] Canonical Milestones 13, 14, and 15 meet their acceptance criteria.
- [ ] Existing baseline behavior has not regressed.
- [ ] Full distributed execution works with stable workers.
- [ ] Auth, sessions, CSRF, ownership, redaction, and cache isolation are proven.
- [ ] No protected demo/fallback/inert control remains.
- [ ] Metrics and failure scenarios explain real system behavior.
- [ ] Documentation permits a fresh setup and verification without tribal knowledge.
- [ ] Manual-only/provider steps are clearly distinguished from agent-owned work.

---

## 11. Actions that require the user

The implementation agent must not attempt these with guessed values or by exposing secrets.

1. **Google OAuth console:** configure the OAuth client intended for PulseGrid with the exact authorized redirect URI `http://localhost:5173/login/oauth2/code/google`. If the existing client is branded for another application, create a dedicated PulseGrid client. Configure the consent screen/test user as required.
2. **GitHub OAuth App:** confirm the callback URL is exactly `http://localhost:5173/login/oauth2/code/github`. A webhook is not required for login. Ensure the credentials belong to an OAuth App, not an unrelated GitHub App.
3. **Real provider consent:** after the agent proves mocked callback behavior, personally complete one Google and one GitHub login so provider consent/MFA remains under your control. Report only pass/failure text, never credential values.
4. **Credential hygiene:** if any OAuth secret was ever committed, pasted into a task, logged, or shared, rotate it in the provider console. The agent cannot prove off-repository exposure.
5. **PEM/private key decision:** identify the ignored local PEM/key mentioned in the prior handoff. If it belongs to an unused GitHub App, revoke/delete that app key and remove the local file yourself; if it is required elsewhere, move it to an appropriate secret store. Do not ask the agent to display it.
6. **Exposure decision:** before any non-loopback deployment, decide the real HTTPS origin, secure-cookie setting, CORS origins, registration policy, provider redirect URIs, image allowlist, artifact retention, and who may submit trusted workloads. The current Docker-socket design is not a safe untrusted multi-tenant sandbox.
7. **Local prerequisites:** keep Docker Desktop available during the final full-stack/failure test window and approve any deliberate local service interruption required by the documented scenarios.

Everything else in this plan is agent-owned implementation or verification work.

---

## 12. Required final handoff format

The completing agent must update `docs/PULSEGRID_IMPLEMENTATION_AND_OAUTH_AUDIT_HANDOFF.md` or create a clearly named successor containing:

- exact files changed, grouped by work package;
- each audit finding and its disposition;
- migrations/config/API behavior changed;
- automated and manual commands with pass/fail results;
- live worker restart/freshness and full-lifecycle evidence;
- OAuth mocked evidence and separately marked user/provider evidence;
- metrics/failure scenario coverage;
- any remaining risk or explicit user-approved deferral;
- final `git status --short --branch` and the commit/push state;
- a statement that no secret values were recorded.

The final summary must lead with whether the project actually meets the Definition of Done. A green build alone is not completion.
