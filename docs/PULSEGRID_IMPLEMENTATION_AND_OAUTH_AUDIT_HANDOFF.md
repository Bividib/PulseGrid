# PulseGrid implementation and OAuth audit handoff

**Date:** 2026-07-13
**Repository:** `C:\Projects\PulseGrid`
**Canonical implementation plan:** `docs/PULSEGRID_FINAL_UI_BACKEND_WIRING_PLAN.md`
**Purpose:** evidence-based handoff for expert and Codex review

## 1. Executive status

The current working tree contains a broad implementation of the final UI/backend wiring plan, followed by a focused OAuth configuration and security pass. The implemented surface includes authentication, PostgreSQL-backed sessions, CSRF protection, owner-scoped job access, user-filtered realtime delivery, expanded read APIs, a routed React application, job/topology/settings screens, additional scheduling policies, initial metrics, image-policy enforcement, migrations, and focused tests.

This document does **not** claim that the entire Definition of Done is conclusively complete. The following limitations remain material:

1. GitHub OAuth reaches GitHub's valid application login screen, but the client secret cannot be proven until a user completes the callback.
2. Google currently rejects the request with `redirect_uri_mismatch`. The Google OAuth client must authorize the exact URI `http://localhost:5173/login/oauth2/code/google`.
3. Milestone 15 observability is only partially represented by the current metrics implementation. The plan calls for substantially more counters, timers, gauges, and failure-simulation coverage.
4. The plan's full backend, Playwright, Testcontainers, and manual multi-user smoke gates were not all rerun during the OAuth follow-up described here.
5. The working tree already contains a large, uncommitted implementation diff. Nothing was staged, committed, pushed, reset, cleaned, or overwritten as part of the OAuth follow-up.

The report deliberately separates implemented code, observed runtime behavior, verification evidence, and items that remain blocked or require an independent audit.

## 2. Scope and authority used

The implementation was evaluated against these sources, in precedence order:

1. The user's primary implementation request.
2. `docs/PULSEGRID_FINAL_UI_BACKEND_WIRING_PLAN.md`.
3. `IMPLEMENTATION.md`.
4. `.agents/AGENTS.md`.
5. Current repository contracts and migrations.
6. `docs/AGENT_COLLABORATION_HANDOFF.md` and the older codebase audit as historical evidence.

The following architectural constraints were preserved:

- PostgreSQL remains the durable source of truth.
- Solace remains the command/event transport.
- REST snapshots remain authoritative; WebSocket messages trigger refresh and do not replace durable state.
- The control plane remains modular rather than being split into speculative microservices.
- Existing locking, outbox, fencing, retry, recovery, and capacity-accounting boundaries were preserved.
- Docker-socket execution is documented as trusted-workload infrastructure, not a secure multi-tenant sandbox.

## 3. Implementation breakdown by plan phase

### Phase 0: contract freeze and baseline contracts

Implemented contract-level protections include:

- A stable API error envelope with `code`, `message`, `fieldErrors`, and `requestId`.
- Removal of public `userId` ownership input from `JobSubmissionRequest`.
- Focused reflection/serialization tests in `FinalWiringContractTest`.
- Centralized typed frontend contracts and query keys.
- Preservation of the existing repository and messaging architecture instead of performing a broad rewrite.

Important files:

- `backend/control-plane/src/main/java/com/pulsegrid/controlplane/api/ApiErrorResponse.java`
- `backend/control-plane/src/main/java/com/pulsegrid/controlplane/api/JobSubmissionRequest.java`
- `backend/control-plane/src/test/java/com/pulsegrid/controlplane/api/FinalWiringContractTest.java`
- `frontend/src/api/contracts.ts`
- `frontend/src/lib/queryKeys.ts`

### Phase 1: migrations, authentication, sessions, CSRF, profile, and settings

#### Database migration

`V3__auth_sessions_and_user_settings.sql` adds:

- `users.display_name` and `users.avatar_url`;
- upgrade-compatible display-name backfill;
- case-insensitive email uniqueness through `lower(email)`;
- provider/subject-based `oauth_accounts` mapping;
- persisted `user_settings` with region, timeout, and retry constraints;
- standard `SPRING_SESSION` and `SPRING_SESSION_ATTRIBUTES` JDBC tables and indexes.

`V4__job_deadlines.sql` adds:

- nullable `job_submissions.deadline_at`;
- a partial index for non-null deadlines.

`V5__widen_session_principal_name.sql` widens `SPRING_SESSION.PRINCIPAL_NAME` to 254 characters so every accepted email can be persisted as the authenticated principal.

V1 and V2 were not modified for this work.

#### Local authentication

The backend now provides:

- `GET /api/auth/csrf`;
- `GET /api/auth/options`;
- `GET /api/auth/me`;
- `POST /api/auth/register`;
- `POST /api/auth/login`;
- `POST /api/auth/logout`.

Authentication uses Spring Security, a `DaoAuthenticationProvider`, BCrypt password hashing, session-fixation migration, and JDBC-backed Spring Session. Authentication state is stored in an HttpOnly, SameSite `Lax` cookie rather than browser local storage.

The auth implementation includes:

- typed `PulseGridPrincipal` identity;
- registration gating;
- normalized email lookup;
- generic invalid-credential handling;
- explicit current-user serialization;
- session invalidation on logout;
- profile and job-default settings endpoints.

#### CSRF

CSRF remains enabled. The frontend retrieves a token from `/api/auth/csrf` and attaches the server-specified CSRF header to unsafe requests. The shared client does not disable CSRF for `/api/**`.

#### OAuth behavior

OAuth provider registration is conditional. A provider is exposed only when enabled and backed by nonblank credentials. The user service requires:

- Google `email_verified=true`;
- a verified primary GitHub email from the GitHub email API;
- stable provider subject mapping rather than using mutable email as the OAuth identity.

OAuth tokens are not returned to the browser or stored in local storage.

Important files:

- `backend/control-plane/src/main/resources/db/migration/V3__auth_sessions_and_user_settings.sql`
- `backend/control-plane/src/main/resources/db/migration/V4__job_deadlines.sql`
- `backend/control-plane/src/main/resources/db/migration/V5__widen_session_principal_name.sql`
- `backend/control-plane/src/main/java/com/pulsegrid/controlplane/auth/`
- `backend/control-plane/src/main/java/com/pulsegrid/controlplane/config/SecurityConfig.java`
- `backend/control-plane/src/main/java/com/pulsegrid/controlplane/config/OAuthClientConfig.java`
- `backend/control-plane/src/test/java/com/pulsegrid/controlplane/auth/AuthSecurityWebTest.java`
- `backend/control-plane/src/test/java/com/pulsegrid/controlplane/persistence/FlywayUpgradeIntegrationTest.java`

### Phase 2: authorization and realtime isolation

The application now derives ownership from `PulseGridPrincipal` instead of accepting ownership from public payloads.

Job-facing controller and repository paths were changed to owner-scope:

- list and pagination;
- job detail;
- attempts;
- safe events;
- log tail;
- cancellation;
- search and activity;
- cluster recent-job views.

The intended ownership-miss behavior is `404`, preventing another user from learning that a job exists. Worker views are shaped so a worker can be shown as busy without disclosing another user's job.

Realtime delivery was changed from broadcast behavior to user-indexed delivery:

- WebSocket sessions are indexed by authenticated user UUID.
- The durable projection query carries `owner_id` internally.
- `owner_id` is used for routing and is not part of the public realtime payload.
- `ConcurrentWebSocketSessionDecorator` serializes/bounds writes.
- failed or closed sessions are removed.
- WebSocket origins use the configured allowlist rather than a wildcard.
- the frontend connects only after authentication and closes/retry-cancels on logout.
- reconnect invalidates authoritative REST queries rather than appending WebSocket data as truth.

Important files:

- `backend/control-plane/src/main/java/com/pulsegrid/controlplane/auth/PulseGridPrincipal.java`
- `backend/control-plane/src/main/java/com/pulsegrid/controlplane/realtime/RealtimeWebSocketHandler.java`
- `backend/control-plane/src/main/java/com/pulsegrid/controlplane/config/WebSocketConfig.java`
- `backend/control-plane/src/main/java/com/pulsegrid/controlplane/projection/JobEventProjectionRow.java`
- `backend/control-plane/src/main/java/com/pulsegrid/controlplane/projection/JdbcJobEventProjectionRepository.java`
- `backend/control-plane/src/main/java/com/pulsegrid/controlplane/projection/JobEventRealtimePublisher.java`
- `backend/control-plane/src/test/java/com/pulsegrid/controlplane/projection/JobEventRealtimePublisherTest.java`
- `frontend/src/hooks/useRealtime.ts`

### Phase 3: API read models and operational queries

The backend surface now includes:

- paginated/filterable/sortable owner-scoped jobs;
- job detail, attempts, safe event summaries, and bounded log tails;
- cluster list/detail, cluster workers, and current-user recent cluster jobs;
- worker list/detail with busy-state privacy;
- bounded global search;
- bounded current-user activity;
- active and available scheduler-policy metadata;
- persisted profile and settings operations.

Relevant endpoints include:

```text
GET    /api/jobs
POST   /api/jobs
GET    /api/jobs/{jobId}
GET    /api/jobs/{jobId}/attempts
GET    /api/jobs/{jobId}/events
GET    /api/jobs/{jobId}/attempts/{attemptId}/logs/{stream}
POST   /api/jobs/{jobId}/cancel

GET    /api/clusters
GET    /api/clusters/{clusterId}
GET    /api/clusters/{clusterId}/workers
GET    /api/clusters/{clusterId}/jobs

GET    /api/workers
GET    /api/workers/{workerId}

GET    /api/search
GET    /api/activity
GET    /api/scheduler/policies
GET    /api/settings
PUT    /api/settings
PUT    /api/profile
```

The read-model changes retain SQL in repository/catalog boundaries rather than embedding persistence logic in controllers.

### Phase 4: frontend foundation and authentication

The former monolithic/manual hash routing was replaced with `createHashRouter`. Public and protected routes are now explicit:

```text
Public:
/
/signin
/register
/auth/callback

Protected:
/jobs
/jobs/:jobId
/create
/clusters
/clusters/:clusterId
/workers
/workers/:workerId
/history
/settings
```

Frontend responsibilities were split into:

- `api/` for typed API operations;
- `auth/` for session coordination and route protection;
- `layout/` for the authenticated shell;
- `pages/` for route-level behavior;
- `hooks/useRealtime.ts` for reconnect/invalidation;
- `lib/` for query keys and shared behavior.

The shared API client provides:

- `credentials: "include"`;
- JSON content negotiation;
- CSRF attachment on unsafe requests;
- shared error-envelope parsing;
- `AbortSignal` support;
- correct `204` handling;
- typed authentication-required errors.

Protected screens no longer silently substitute operational demo data after an API failure. The landing page retains only clearly illustrative product content.

OAuth buttons are driven by `/api/auth/options`; disabled providers are not rendered.

### Phase 5: jobs, create flow, and detail

The frontend includes:

- a server-backed jobs list;
- URL-backed filtering, sorting, and pagination;
- a create-job flow with validation;
- versioned draft/clone handling;
- secret omission during clone;
- job detail tabs and lifecycle data;
- bounded logs and safe events;
- real cancellation handling;
- explicit loading, empty, error, and not-found states.

The public submission contract does not contain `userId`; the backend injects ownership from the authenticated principal.

Important files:

- `frontend/src/pages/JobsPage.tsx`
- `frontend/src/pages/CreateJobPage.tsx`
- `frontend/src/pages/JobDetailPage.tsx`
- `frontend/src/api/jobs.ts`
- `backend/control-plane/src/main/java/com/pulsegrid/controlplane/api/JobController.java`

### Phase 6: topology, history, shell utilities, and settings

The frontend includes real routes for:

- clusters and cluster detail;
- workers and worker detail;
- terminal-job history;
- settings/profile/defaults/diagnostics;
- top-level search and recent activity through backend endpoints.

The shell no longer presents a permanent fake health or WebSocket-connected claim. Settings are limited to implemented profile, defaults, and diagnostic information; deferred themes, API access, password reset, remember-me, and notification preferences are not represented as functioning features.

Important files:

- `frontend/src/pages/TopologyPages.tsx`
- `frontend/src/pages/SettingsPage.tsx`
- `frontend/src/layout/AppShell.tsx`
- `frontend/src/api/topology.ts`
- `frontend/src/api/settings.ts`
- `frontend/src/api/operations.ts`
- `backend/control-plane/src/main/java/com/pulsegrid/controlplane/api/OperationalQueryController.java`

### Phase 7: canonical Milestone 14 scheduling policies

The current tree includes:

- FIFO job selection as the default;
- priority selection with aging;
- shortest-job-first selection;
- deadline/least-slack selection;
- best-fit cluster selection;
- least-loaded local placement;
- best-fit local placement;
- spread local placement.

Configuration maps policy IDs to implementations and fails on unknown IDs rather than silently falling back. Focused tests exercise deterministic fallback and priority/deadline behavior.

Important files:

- `backend/control-plane/src/main/java/com/pulsegrid/controlplane/config/SchedulerPolicyConfig.java`
- `backend/control-plane/src/main/java/com/pulsegrid/controlplane/scheduler/policy/`
- `backend/control-plane/src/main/java/com/pulsegrid/controlplane/cluster/placement/`
- `backend/control-plane/src/test/java/com/pulsegrid/controlplane/scheduler/policy/AdditionalJobPoliciesTest.java`
- `backend/control-plane/src/test/java/com/pulsegrid/controlplane/config/SchedulerPolicyConfigTest.java`

Adaptive/ML scheduling remains explicitly future work.

### Phase 8: canonical Milestone 15 observability and hardening

Implemented hardening includes:

- a shared allowed-image policy in `backend/common`;
- admission-side image validation;
- worker-side defense-in-depth image validation before Docker execution;
- configuration forwarding through Docker Compose;
- a documented trusted-workload/Docker-socket boundary;
- explicit Prometheus exposure configuration;
- initial Micrometer gauges for queued jobs, running attempts, retries, dead letters, and pending outbox rows;
- a Testcontainers migration-upgrade test;
- documentation updates for architecture, schema, failure modes, and scaling.

This phase is **partial** relative to the plan. `PulseGridStateMetrics` currently represents only a subset of the required bounded metrics. The repository does not yet demonstrate the entire requested failure-simulation matrix or DB-backed integration suite for every owner-scoped, locking, lifecycle, cancellation, and recovery path.

Important files:

- `backend/common/src/main/java/com/pulsegrid/common/security/`
- `backend/control-plane/src/main/java/com/pulsegrid/controlplane/admission/ImageAdmissionPolicy.java`
- `backend/worker-agent/src/main/java/com/pulsegrid/worker/executor/DockerJobExecutor.java`
- `backend/control-plane/src/main/java/com/pulsegrid/controlplane/observability/PulseGridStateMetrics.java`
- `backend/control-plane/src/test/java/com/pulsegrid/controlplane/persistence/FlywayUpgradeIntegrationTest.java`
- `README.md`
- `docs/architecture.md`
- `docs/database-schema.md`
- `docs/failure-modes.md`
- `docs/scaling-notes.md`

## 4. OAuth credential and local-runtime changes

### 4.1 Credential handling

Real provider credentials had been placed in tracked `.env.example`. The following remediation was performed without printing credential values:

1. Created repository-root `.env` from the configured values.
2. Restored credential fields in `.env.example` to empty placeholders.
3. Confirmed `.env` is ignored by Git.
4. Confirmed no configured Google or GitHub credential value appears in a tracked file.
5. Added `*.pem` and `*.key` to `.gitignore`.
6. Left the existing PEM file untouched because deletion/revocation is destructive and requires an explicit user decision.

The PEM is not read anywhere in PulseGrid. GitHub OAuth Apps use a client ID and client secret; a private key is associated with the separate GitHub App authentication model.

If the secrets were ever committed or pushed before this remediation, they must be rotated. The current scan only establishes that the present tracked working tree contains no configured credential value.

### 4.2 Docker Compose forwarding

The control-plane service now receives:

```text
PULSEGRID_OAUTH_GOOGLE_ENABLED
GOOGLE_CLIENT_ID
GOOGLE_CLIENT_SECRET
PULSEGRID_OAUTH_GITHUB_ENABLED
GITHUB_CLIENT_ID
GITHUB_CLIENT_SECRET
PULSEGRID_OAUTH_REDIRECT_BASE_URL
```

The frontend container now receives `VITE_BACKEND_URL=http://control-plane:8080`, and Vite proxies API, WebSocket, authorization, and OAuth callback routes to the control plane.

### 4.3 Explicit public OAuth callback origin

An initial live Google authorization attempt exposed an internal-host callback:

```text
http://control-plane:8080/login/oauth2/code/google
```

That URI is invalid outside Docker. `OAuthClientConfig` was changed to support an explicit `PULSEGRID_OAUTH_REDIRECT_BASE_URL`. Docker Compose defaults it to:

```text
http://localhost:5173
```

The resulting callbacks are now deterministic and browser-reachable:

```text
http://localhost:5173/login/oauth2/code/google
http://localhost:5173/login/oauth2/code/github
```

This avoids trusting proxy host rewriting for a security-sensitive OAuth redirect.

### 4.4 Provider configuration required

Recommended local provider settings are:

```text
Application/homepage URL:
http://localhost:5173

GitHub authorization callback URL:
http://localhost:5173/login/oauth2/code/github

Google authorized redirect URI:
http://localhost:5173/login/oauth2/code/google
```

No GitHub webhook is required. The GitHub scopes requested by PulseGrid are `read:user` and `user:email`. Google requests `openid`, `profile`, and `email`.

### 4.5 Observed OAuth state

| Provider | Registration exposed | Redirect generated | Provider response | Conclusion |
|---|---:|---:|---|---|
| GitHub | Yes | Correct localhost callback | GitHub displayed “continue to PulseGridOAuth” login | Client ID and authorization request are accepted; secret/callback exchange requires a real login |
| Google | Yes | Correct localhost callback | `Error 400: redirect_uri_mismatch` | Client ID is recognized, but the Google Console client does not yet authorize the required callback |

No user credentials were entered and no provider consent was granted during verification.

## 5. Security design review notes

### Implemented controls

- Passwords are BCrypt-hashed.
- Sessions are server-side and persisted through Spring Session JDBC.
- Session cookies are HttpOnly, SameSite `Lax`, scoped to `/`, and configurable as Secure.
- Session fixation protection migrates the session after authentication.
- CSRF remains enabled for cookie-authenticated mutations.
- Authentication failures use stable/generic errors rather than disclosing account existence.
- CORS/WebSocket origins are configured explicitly rather than using wildcards.
- Security headers include a restrictive Content Security Policy.
- OAuth requires verified email ownership.
- OAuth identity uses provider subject mapping.
- OAuth tokens and secrets are not serialized to the frontend.
- Ownership comes from a typed authenticated principal.
- Public job submission cannot choose a `userId`.
- job data and realtime messages are routed by owner.
- events, environment values, logs, and operational read models are intended to be bounded and redacted.
- image policies run at admission and worker execution boundaries.
- Docker-socket trust limitations are stated explicitly.
- real credentials are held in ignored `.env`, not the tracked example.
- private-key file patterns are ignored.

### Security-sensitive audit targets

The next reviewer should pay particular attention to:

1. Every SQL predicate used by job list/detail/attempt/event/log/cancel/search/activity paths, confirming owner UUID is mandatory.
2. `404` behavior for cross-user job access, including log and cancellation paths.
3. worker-detail serialization when the active attempt belongs to another user.
4. WebSocket handshake authentication and origin enforcement through the complete Spring filter/upgrade path.
5. owner propagation from durable projection SQL through `JobEventProjectionRow` without browser serialization.
6. CSRF enforcement on register, login, logout, job submission, cancellation, settings, and profile changes.
7. session invalidation and private query-cache clearing on logout/401.
8. OAuth account-linking races and normalized-email conflict behavior.
9. environment/event/log redaction for nested or unexpectedly typed values.
10. parity between admission-side and worker-side allowed-image interpretation.
11. whether empty image-policy configuration is acceptable in every active profile.
12. production configuration for Secure cookies, TLS termination, closed registration, and non-loopback exposure.

## 6. Verification evidence

### Commands and checks completed during the OAuth follow-up

| Check | Result |
|---|---|
| `docker compose config --quiet` | Passed |
| control-plane Docker image build | Passed; main and test sources compiled, Maven package used `-DskipTests` |
| control-plane `/actuator/health` | `UP` |
| `/api/auth/options` through backend | Google and GitHub both reported enabled |
| `/api/auth/options` through frontend proxy | Google and GitHub both reported enabled |
| provider authorization endpoints | Both returned HTTP 302 to the correct provider |
| generated callback URIs | Both resolve to `http://localhost:5173/login/oauth2/code/{provider}` |
| browser sign-in page | Both OAuth controls rendered with local authorization links |
| GitHub provider landing | Valid PulseGridOAuth login page displayed |
| Google provider landing | Blocked by Google `redirect_uri_mismatch` |
| `npm run build` in frontend container | Passed: TypeScript and Vite production build |
| `git diff --check` | Passed; only line-ending conversion warnings were reported |
| tracked credential-value scan | Zero tracked matches |
| `.env` ignore check | Passed |
| PEM ignore check | Passed |
| control-plane startup logs | Application started; no OAuth startup exception |

### Checks not claimed as complete in this handoff

The following plan gates should be rerun by the final auditor before declaring the entire implementation complete:

```powershell
cd C:\Projects\PulseGrid\backend
$env:JAVA_HOME='C:\Program Files\Java\jdk-21.0.10'
$env:Path="$env:JAVA_HOME\bin;$env:Path"
mvn test
mvn -q -DskipTests package

cd C:\Projects\PulseGrid\frontend
npm ci
npm run build
npm run test:e2e

cd C:\Projects\PulseGrid
git diff --check
docker compose config --quiet
```

The full manual plan smoke test should also cover:

- clean migration and V2-to-latest migration;
- registration, refresh persistence, and logout;
- CSRF rejection without a valid token;
- trusted-image submit/run/inspect/cancel/clone/history workflow;
- two-user HTTP and realtime isolation;
- backend restart with persisted session;
- WebSocket reconnect and REST recovery;
- explicit UI errors during backend outage;
- completed Google and GitHub OAuth callbacks after provider configuration.

## 7. Definition-of-Done status matrix

The statuses below are intentionally conservative.

| Definition-of-Done item | Status | Evidence or limitation |
|---|---|---|
| Personal-project landing | Implemented | React landing and Playwright contract exist |
| Register/login/logout/refresh | Implemented, final smoke needed | Spring auth/session implementation present |
| Configured OAuth | Partial/blocker | GitHub reaches login; Google callback not authorized |
| CSRF enabled and exercised | Implemented, full suite rerun needed | backend security config and frontend CSRF contract |
| PostgreSQL-backed sessions | Implemented | V3 standard Spring Session schema and configuration |
| Protected routes require auth | Implemented | `RequireAuth` and Spring Security |
| Ownership derives from principal | Implemented | public request omits `userId` |
| Owner-scoped job paths | Implemented, audit target | controller/repository changes require adversarial review |
| Worker job privacy | Implemented, audit target | verify serialization with cross-user fixture |
| No protected demo fallback | Implemented | Playwright failure contract present |
| Server filters/sort/pagination | Implemented | paginated job API and frontend URL state |
| Truthful placement/read models | Implemented, integration test recommended | expanded job/topology records |
| Bounded/sanitized outputs | Implemented, fuzz review recommended | redaction/log/event paths changed |
| Create/clone/cancel/log/settings/search/activity | Implemented, full E2E needed | routes and clients present |
| Cluster/worker/history/detail routes | Implemented | routed frontend pages and APIs present |
| WebSocket auth/origin/ownership/reconnect | Implemented, full-stack adversarial test needed | user-indexed handler and frontend hook |
| No permanent fake status/connectivity UI | Implemented | new shell/diagnostics behavior |
| Deferred fake controls absent | Implemented by current UI structure | final visual/manual audit advised |
| Priority aging/SJF/least-slack/best-fit/spread | Implemented | policy classes and focused tests |
| Adaptive/ML deferred | Implemented | landing labels it future work |
| Bounded Micrometer metrics | Partial | five state gauges exist; plan requires broader coverage |
| Failure scenarios reproducible/documented | Partial | documentation exists but complete scenario matrix is not demonstrated |
| Docker trust boundary/image policy | Implemented | shared policy plus README warning |
| Keyboard/contrast/Axe/responsive | Partial verification | focused Axe/overflow test exists; plan asks for broader route coverage |
| Flyway upgrade and DB repository tests | Partial | migration Testcontainers test exists; repository matrix incomplete |
| Backend/frontend/E2E/diff/Compose gates | Partial verification | build/diff/Compose passed; full Maven and E2E rerun still required |
| Manual smoke | Partial | stack/OAuth wiring tested; complete job/two-user/restart flow not claimed |

## 8. Known review concerns and recommended follow-up

### 8.1 Google Console configuration

Add this exact authorized redirect URI to the Google OAuth client:

```text
http://localhost:5173/login/oauth2/code/google
```

The earlier provider page identified the Google OAuth application as `JobAppHelper`. Confirm that reusing that client is intentional. For clean separation and consent-screen clarity, a dedicated PulseGrid OAuth client is preferable.

### 8.2 Example OAuth defaults

The current `.env.example` enables both OAuth providers while leaving their credential placeholders blank. `.env.example` is not loaded automatically, but copying it verbatim without filling credentials will make the control plane fail fast. An auditor should decide whether the example should return to the plan's safer disabled defaults:

```text
PULSEGRID_OAUTH_GOOGLE_ENABLED=false
PULSEGRID_OAUTH_GITHUB_ENABLED=false
```

The real ignored `.env` can remain enabled.

### 8.3 PEM lifecycle

The PEM remains on disk but is ignored and unused. If it came from an accidentally created GitHub App:

1. revoke the private key in GitHub;
2. delete the local PEM;
3. retain only the OAuth App client ID/secret.

Do not merely rely on `.gitignore` if the key was ever committed, uploaded, or shared.

### 8.4 Observability completeness

The current metrics class does not yet cover all planned dimensions, including decision outcomes, placement, capacity age, worker freshness/status, execution result/duration, realtime delivery/projection lag, cancellation, and bounded API latency/error measurements. This is the largest implementation gap relative to Phase 8.

### 8.5 Database-backed security and concurrency tests

The migration test is useful but does not replace real PostgreSQL tests for owner predicates, scheduler locking, active-attempt invariants, lifecycle/fencing, cancellation, recovery, and placement/capacity accounting. These should be prioritized before a production-like claim.

### 8.6 OAuth secret validation boundary

Generating an authorization redirect validates local registration and the client ID shape. Reaching the provider login validates that the provider accepts the client ID and request. The client secret is not sent until the authorization-code callback. Therefore, neither provider secret should be described as conclusively validated until a real callback succeeds.

## 9. Working-tree and delivery state

- The repository was already heavily modified as part of the broader implementation plan.
- Unrelated/user-owned changes were preserved.
- No destructive Git command was used.
- No file was staged.
- No commit was created.
- No branch was changed.
- Nothing was pushed.
- No pull request was created.
- The ignored `.env` contains runtime credentials and must never be staged.
- The ignored PEM must be revoked/deleted if it is not intentionally retained.

Reviewers should inspect the current working-tree diff directly and should not assume this report replaces source review. In particular, untracked new source files will not appear in ordinary `git diff` output unless explicitly included in the review tooling.

## 10. Suggested audit order

For an efficient independent review:

1. Run the credential/ignore checks without printing values.
2. Review V3/V4 upgrade safety and run the migration Testcontainers test.
3. Review Spring Security, session, CSRF, and OAuth account-linking behavior.
4. Trace owner UUID from authentication through every SQL read/action and realtime route.
5. Review redaction and worker-detail privacy.
6. Review scheduler policy determinism and configuration failure behavior.
7. Review image-policy parity and Docker trust assumptions.
8. Run the full Maven suite.
9. Run frontend build, Playwright, Axe, and responsive checks.
10. Run a two-user full-stack smoke test.
11. Correct Google Console configuration and complete both OAuth callbacks.
12. Expand Milestone 15 metrics, failure scenarios, and DB-backed coverage before declaring the entire plan complete.

## 11. Conclusion

The implementation establishes the intended authenticated, owner-scoped, session-backed PulseGrid product surface and resolves the local OAuth wiring/security problems discovered during live testing. GitHub authorization is ready for a real user callback. Google is blocked on one explicit provider-console redirect setting. The current implementation is substantial, but a rigorous completion claim should wait for the full verification matrix and the remaining Milestone 15 work identified above.
