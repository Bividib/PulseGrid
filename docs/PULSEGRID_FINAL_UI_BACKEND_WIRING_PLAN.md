# PulseGrid Final UI and Backend Wiring Implementation Plan

**Audience:** implementation agent

**Canonical location:** `docs/PULSEGRID_FINAL_UI_BACKEND_WIRING_PLAN.md`

**Audited against:** GitHub `origin/main` at `3bf4b7245f8bbcc5bb92d6144518e299fc49f5e5`, merged 2026-07-13

**Primary source of truth:** `IMPLEMENTATION.md`

**Goal:** finish the authenticated product surface, close remaining canonical roadmap gaps, and leave no fake operational behavior.

## Implementation audit update — 2026-07-13

The first implementation pass is present in the working tree and documented in `docs/PULSEGRID_IMPLEMENTATION_AND_OAUTH_AUDIT_HANDOFF.md`. A subsequent code, test, browser, and live-Compose audit found that the project is **not yet accepted as complete**.

`docs/PULSEGRID_FINAL_COMPLETION_AUDIT_AND_ACTION_PLAN.md` is now the authoritative remaining-work and acceptance plan. Continue to use this document for the intended product/API/UI contracts, but use the completion plan for priority, remediation details, regression tests, manual-user actions, and final gates.

Current status:

| Original phase | Audit status | Remaining acceptance condition |
|---|---|---|
| Phase 0 | Implemented baseline; recheck at delivery | Preserve the dirty working tree and record final Git state |
| Phase 1 | Implemented, not accepted | Fix request validation, persisted profile context, logout/error handling, and OAuth concurrency/subject validation |
| Phase 2 | Implemented, not accepted | Prove two-user REST/search/activity/worker/realtime isolation and recursive redaction |
| Phase 3 | Implemented, not accepted | Correct exact-cluster semantics, pagination/status validation, worker owner link, log bounds, and repository/controller boundaries |
| Phase 4 | Implemented, not accepted | Clear all private caches on 401/logout, recover CSRF acquisition, and complete auth form behavior |
| Phase 5 | Implemented, not accepted | Restore full workflow/regression coverage and prove a live job lifecycle |
| Phase 6 | Implemented, not accepted | Complete overlay accessibility, route/control coverage, and full-stack verification |
| Phase 7 | Substantially implemented | Prove bounded decision context and all deterministic policy/fallback tests |
| Phase 8 | Incomplete | Complete metrics, safe failure simulation, DB/full-stack tests, runbooks, and all final gates |

Release-blocking evidence: all Compose worker services currently restart because Spring cannot instantiate `DockerJobExecutor`, which has ambiguous constructors. The existing Maven suite passes but has no worker application-context test that detects this wiring failure. Fix and prove worker stability before advancing to other completion work.

Audit verification baseline:

- backend Maven tests pass with the installed Java 21 runtime;
- frontend production build passes;
- the current Playwright suite passes eight project executions, but covers only four mocked scenarios;
- `git diff --check` and `docker compose config --quiet` pass;
- public/auth browser smoke passes;
- live distributed execution fails until worker startup is repaired.

No Definition-of-Done checkbox below should be marked complete solely from the first implementation handoff. Mark it only after its corresponding completion-plan evidence is recorded.

---

## 0. Authority, baseline, and working rules

Read these before changing code:

1. `.agents/AGENTS.md`
2. `IMPLEMENTATION.md`
3. `docs/AGENT_COLLABORATION_HANDOFF.md`, treating its Git-state section as historical
4. `docs/audits/2026-07-10-pr-2-codebase-audit.md`
5. `README.md`
6. This plan
7. Only then, the files named in the relevant phase below

When documents disagree:

1. The user's current request wins.
2. `IMPLEMENTATION.md` owns product and architecture direction.
3. `origin/main` code and migrations own the implemented contract.
4. This document owns the remaining UI/auth/wiring execution order.
5. Record any unavoidable deviation in this file and in the final handoff.

Do not rescan the whole repository. At the start of each phase, inspect only:

- `git status --short --branch`;
- `git log --oneline -15 origin/main`;
- `git diff --name-status origin/main...HEAD`;
- the files listed for that phase;
- directly related tests and SQL.

Do not overwrite unrelated work. Do not edit V1 or V2 migrations. Keep controllers thin, SQL in the existing repository boundary, PostgreSQL authoritative, and WebSocket messages advisory.

### 0.1 Verified main-branch baseline

PR #2 is merged. Main already contains:

- admission and durable submission;
- transactional outbox and typed Solace contracts;
- worker identity, heartbeats, freshness, and registry projection;
- FIFO job selection, best-fit cluster selection, and least-loaded worker placement;
- global routing and regional placement;
- Docker execution, local artifacts, lifecycle persistence, timeout, and cancellation;
- recovery, retry backoff, dead-letter state, and capacity snapshots;
- job detail, attempts, events, log-tail, cluster, worker, and WebSocket endpoints;
- TanStack Query and a typed frontend API module;
- a partially backend-wired dashboard.

Main does not yet provide:

- authentication, persisted sessions, CSRF handling, or user-derived submission ownership;
- owner-scoped job reads/actions or owner-filtered realtime events;
- server-side job filtering/pagination or actual placement in `JobSummary`;
- cluster/worker detail contracts;
- real settings/profile endpoints;
- a real topbar search or recent-activity surface;
- the canonical Milestone 14 policy set;
- complete Milestone 15 metrics, failure simulation, and DB-backed integration coverage.

Current frontend debt is verified on main:

- `App.tsx` contains `demoJobs`, `demoWorkers`, `demoClusters`, offline demo fallback, and a hard-coded seeded user UUID;
- `System healthy` and `View metrics` are decorative;
- sign-in/register controls do not authenticate;
- `Forgot password` and current OAuth expectations are not backed by real flows;
- `App.tsx` and `PublicPages.tsx` are oversized;
- API types contain compatibility aliases such as camelCase and snake_case timestamps.

### 0.2 Non-negotiable implementation rules

- No protected screen may substitute demo data after an API failure.
- Every visible control must work, be honestly disabled with an explanation, or be removed.
- Never return `403` for another user's job. Return `404` to avoid disclosing existence.
- PostgreSQL REST snapshots are truth. WebSocket events only invalidate/refetch snapshots.
- Do not expose fencing tokens, assignment generations, filesystem paths, raw exception traces, OAuth tokens, password hashes, session identifiers, or sensitive environment values.
- Do not add Redux, Next.js, a microservice split, CDC, object storage, ML services, or recurring schedules.
- Do not claim this Docker-socket architecture safely runs untrusted workloads.
- Implement in phase order. Each phase must pass its gate before the next begins.

---

## 1. Final product and design direction

PulseGrid remains a local-first, event-driven distributed research scheduler:

- Java 21, Spring Boot, Maven;
- PostgreSQL and Flyway;
- Solace PubSub+ through JMS;
- modular control plane plus worker-agent processes;
- React, Vite, TypeScript, TanStack Query;
- Docker-based execution and local artifact files;
- raw WebSocket refresh signals.

Keep the approved light visual language:

- white and pale-neutral surfaces;
- green accent with accessible contrast;
- restrained borders, shadows, and radii;
- generous spacing and one primary task per page;
- desktop and mobile layouts without horizontal page overflow;
- no permanent healthy/connected badges;
- no dark mode in this scope.

Protected routes:

```text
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

Public routes:

```text
/
/signin
/register
/auth/callback
```

There is no generic overview dashboard and no standalone Metrics page in this phase. Operational metrics remain at Actuator/Prometheus endpoints; job-level measurements appear on job detail.

### 1.1 Public landing

The landing page describes a personal project, not a commercial SaaS company.

Top navigation:

```text
PulseGrid                                      Sign in   Get started
```

Required sections:

- a small `Personal project` label;
- headline: `Personal distributed job scheduling, built for learning and experimentation.`;
- a short explanation of routing containerized jobs, observing lifecycle state, and recovering from failures;
- bullets for learning, open-source friendliness, and local-first operation;
- an illustrative dashboard preview clearly presented as illustrative;
- feature cards for search/inspection, realtime visibility, lifecycle metrics, and trustworthy history;
- scheduling cards for FIFO, priority with aging, shortest-job-first, deadline/least-slack, best-fit, and spread;
- an explicit `Adaptive/ML — future work` card, not an implemented claim;
- a flow diagram: jobs → regions → workers → outcomes;
- one `Get started` CTA;
- a minimal project footer.

Remove pricing, company, newsletter, testimonials, sales language, middle navigation links, technology marquees, social-follow sections, and fake-selectable styling on strategy cards.

### 1.2 Authentication pages

Sign in fields:

- email;
- password;
- show/hide password.

Registration fields:

- display name;
- email;
- password;
- confirm password.

Remove `Remember me` and `Forgot password` in this scope. Password reset and per-session remember-me cookies are not implemented. OAuth buttons render only when `GET /api/auth/options` reports the corresponding provider enabled.

### 1.3 Protected shell

Sidebar:

```text
Jobs
Create Job
Clusters
Workers
History
Settings
```

Topbar:

```text
global search                    recent activity                    user menu
```

The bell is a recent-activity control backed by user-scoped job events. It has no unread badge because read/unread persistence is not in scope. The user menu contains Settings and Sign out.

---

## 2. Architecture decisions fixed by this audit

### 2.1 Authentication and sessions

Use Spring Security, BCrypt, Spring Session JDBC, the existing PostgreSQL `users` table, and a server-side session stored in PostgreSQL with an opaque `pulsegrid_session` cookie.

Do not create a custom `user_sessions` token scheme. Do not put bearer/session tokens in localStorage. Do not implement API tokens in this phase; remove the API Access UI.

Add control-plane dependencies:

```xml
spring-boot-starter-security
spring-boot-starter-oauth2-client
spring-session-jdbc
```

Cookie policy:

- `HttpOnly=true`;
- `SameSite=Lax`;
- `Path=/`;
- `Secure=true` outside the local profile;
- fixed inactivity timeout, default 12 hours;
- session fixation protection on login;
- invalidate session and clear cookie on logout.

Flyway owns the Spring Session tables. Do not use `spring.session.jdbc.initialize-schema=always`. Put the standard PostgreSQL `SPRING_SESSION` and `SPRING_SESSION_ATTRIBUTES` DDL in V3 and test a clean migration.

### 2.2 CSRF, CORS, and browser security

Cookie authentication requires CSRF protection. Do not disable CSRF for `/api/**`.

Implement:

```http
GET /api/auth/csrf
```

Response:

```json
{
  "headerName": "X-XSRF-TOKEN",
  "token": "opaque-value"
}
```

The frontend fetches a token before its first mutation and sends the named header on register, login, logout, submit, cancel, settings, and profile writes. Refetch after authentication changes. Missing/invalid CSRF returns the shared error envelope with `403`.

Use same-origin Vite proxies for `/api` and `/ws`. Do not enable wildcard CORS. Replace WebSocket `setAllowedOrigins("*")` with a configured local origin allowlist. Enable standard security headers and a CSP compatible with the production Vite build.

### 2.3 OAuth

Implement real Google and GitHub OAuth client wiring, configuration-gated:

- Spring Security owns state, redirect, nonce where applicable, and callback validation.
- Request a verified email. GitHub requires email scope and a verified primary address.
- Resolve first by `provider + provider_subject`.
- If no link exists, link only to a user with the same normalized provider-verified email; otherwise create a user.
- Reject an identity without a verified usable email.
- Never auto-link on unverified email.
- Store no provider access/refresh token.
- Success redirects to `/#/auth/callback`; failure uses a non-sensitive error code.
- `GET /api/auth/options` reports effective configuration, not flags alone.

### 2.4 Authorization

Jobs are private to their submitting user. Clusters/workers are shared operational topology.

Derive current user UUID from a typed authenticated principal. Never accept ownership from request JSON, query parameters, route state, or WebSocket messages.

Owner-scope:

- job list/search/history;
- job detail, attempts, events, log tails, cancellation, and clone source;
- recent activity and job search results;
- realtime job events.

### 2.5 Frontend state

Use React Router `createHashRouter` for nested protected routing, TanStack Query for server state, component/form state for transient input, URL search parameters for filters/page/sort, and versioned `sessionStorage` only for create-job drafts and clone handoff.

Do not add another global state library. Do not use localStorage for auth or returned secrets.

---

## 3. Database migrations and data compatibility

The runtime Flyway directory is:

```text
backend/control-plane/src/main/resources/db/migration
```

Root `db/migrations` files are documentation pointers, not executable migrations. Do not add a second executable V3 copy.

### 3.1 V3: auth and user settings

Create:

```text
backend/control-plane/src/main/resources/db/migration/V3__auth_sessions_and_user_settings.sql
```

Required changes:

```sql
ALTER TABLE users
    ADD COLUMN display_name TEXT,
    ADD COLUMN avatar_url TEXT;

UPDATE users SET display_name = username WHERE display_name IS NULL;
ALTER TABLE users ALTER COLUMN display_name SET NOT NULL;

CREATE UNIQUE INDEX users_email_normalized_uq ON users (lower(email));

CREATE TABLE oauth_accounts (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    provider TEXT NOT NULL,
    provider_subject TEXT NOT NULL,
    provider_email TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (provider, provider_subject)
);

CREATE TABLE user_settings (
    user_id UUID PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    default_preferred_region TEXT,
    default_region_mode TEXT NOT NULL DEFAULT 'ANY',
    default_timeout_seconds INTEGER NOT NULL DEFAULT 60,
    default_max_retries INTEGER NOT NULL DEFAULT 1,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK (default_region_mode IN ('ANY', 'PREFER', 'REQUIRE')),
    CHECK (default_region_mode <> 'REQUIRE' OR default_preferred_region IS NOT NULL),
    CHECK (default_timeout_seconds > 0),
    CHECK (default_max_retries >= 0)
);
```

Also add the standard PostgreSQL Spring Session tables/indexes. Use `ON DELETE CASCADE` only for auth/settings tables, not existing job history.

Registration sets existing required `username` to normalized email for local accounts. OAuth-created users receive a stable generated username that does not expose provider subject.

The seeded `local@pulsegrid.dev` user has no password. Do not add a source-controlled default. Its old jobs remain owned by that legacy identity and are not visible to newly registered users.

### 3.2 V4: canonical scheduling completion

Create in the policy phase:

```text
backend/control-plane/src/main/resources/db/migration/V4__job_deadlines.sql
```

Add nullable `job_submissions.deadline_at TIMESTAMPTZ` and a partial index. Application validation requires a future deadline, `deadlineAt > scheduledFor` when both exist, and a deterministic least-slack fallback when no deadline exists.

Do not add benchmark, ML, generic processed-message, recurring-schedule, or decision tables.

### 3.3 Migration verification

Test:

- V1 → V2 → V3 → V4 on empty PostgreSQL;
- upgrade from V2 containing seeded data/jobs;
- normalized-email uniqueness;
- constraints/cascades;
- application and Compose migrator use the same classpath directory.

---

## 4. Backend auth, profile, and security contracts

Use one shared JSON error shape:

```json
{
  "code": "stable.machine.code",
  "message": "Safe user-facing summary",
  "fieldErrors": {
    "email": "Already registered"
  },
  "requestId": "optional-correlation-id"
}
```

Never return exception class names, SQL, stack traces, or credential existence details.

### 4.1 Endpoints

```http
GET  /api/auth/csrf
GET  /api/auth/options
POST /api/auth/register
POST /api/auth/login
POST /api/auth/logout
GET  /api/auth/me
GET  /api/settings
PUT  /api/settings
PUT  /api/profile
```

Register request:

```json
{
  "displayName": "Ada Lovelace",
  "email": "ada@pulsegrid.local",
  "password": "PulseGrid!2026"
}
```

Rules:

- registration must be enabled;
- display name is trimmed, 1–100 characters;
- email is trimmed/lowercased and length/shape validated;
- password is 8–72 characters because BCrypt truncates beyond its limit;
- user/default settings insert transactionally;
- authenticate the new session and return `201`;
- duplicate email returns `409 auth.email_exists` with field error.

Login accepts email/password and uses identical `401 auth.invalid_credentials` for unknown email and wrong password.

`GET /api/auth/me`:

```json
{
  "id": "uuid",
  "displayName": "Ada Lovelace",
  "email": "ada@pulsegrid.local",
  "avatarUrl": null
}
```

`GET /api/auth/options`:

```json
{
  "password": true,
  "registration": true,
  "google": false,
  "github": false
}
```

`PUT /api/profile` edits display name and optional avatar URL. Email is read-only. Validate avatar scheme as HTTPS, with localhost HTTP only in local profile.

`GET/PUT /api/settings` owns only:

```text
defaultPreferredRegion
defaultRegionMode
defaultTimeoutSeconds
defaultMaxRetries
```

Validate region against configured clusters and values against admission limits. No notification, appearance, or API-token settings.

### 4.2 Security rules

Permit frontend static assets, `/api/auth/csrf`, `/api/auth/options`, registration/login, OAuth routes, callbacks, and `/actuator/health`.

Require auth for `/api/auth/me`, logout, all jobs/clusters/workers, search, activity, settings, profile, scheduler policy metadata, and `/ws`.

Prometheus/metrics exposure is configurable and local-only by default. Do not permit every `/actuator/**` route.

### 4.3 Local trust boundary

Authentication does not make Docker execution safe for arbitrary users. Workers mount the Docker socket and therefore have host-equivalent power.

Required:

- registration defaults on only for local development and can be disabled;
- warn before non-loopback exposure;
- limit request size, command length, environment/tag count and size, and logs;
- add configurable image registry/name allowlist at admission and worker execution;
- revalidate image policy in worker so forged broker commands cannot bypass admission;
- do not pass commands through an extra shell unless contract explicitly requests it;
- keep secrets out of events/logs.

This remains a trusted-workload research system, not a production sandbox.

---

## 5. Owner-scoped job service and API

### 5.1 Submission and repository boundaries

Remove `userId` from public `JobSubmissionRequest` and TypeScript `SubmitJobPayload`. Pass `currentUserId` separately from controller into application service and persistence.

Repository methods accept `currentUserId` and join `jobs → job_submissions`. Scope before attempts, events, or artifact paths. Cancellation loads/locks by both job ID and owner in the same transaction.

Add cross-user regression tests for list, detail, attempts, events, logs, cancel, search, activity, worker busy details, and WebSocket delivery.

### 5.2 Server-side job list

Replace unbounded array response:

```http
GET /api/jobs?q=&status=&region=&priority=&createdFrom=&createdTo=&page=0&size=25&sort=createdAt,desc
```

Rules:

- API page zero-based; UI display one-based;
- size 1–100;
- repeatable statuses;
- ISO instants and `createdFrom <= createdTo`;
- sort allowlist: `createdAt`, `queuedAt`, `startedAt`, `finishedAt`, `priority`, `status`;
- append `id` as stable tie-breaker;
- bound parameters and escaped LIKE metacharacters;
- invalid filters/sorts return `400`.

Response:

```json
{
  "items": [],
  "page": 0,
  "size": 25,
  "totalItems": 0,
  "totalPages": 0,
  "sort": "createdAt,desc"
}
```

History reuses this endpoint with terminal statuses.

### 5.3 Job summary/detail

`JobSummary` includes:

```text
id, name, image, command, status, priority
preferredRegion, regionMode
createdAt, queuedAt, routedAt, startedAt, finishedAt
currentAttemptId, currentAttemptStatus
clusterId, clusterName, actualRegion
workerId, workerName
retryCount, nextRetryAt, lastError
```

Resolve placement through `jobs.current_attempt_id → job_attempts → clusters/workers`. UI displays actual region, then preferred, then `any`.

`JobDetail` additionally includes:

```text
submissionId
redactedEnvironment
sensitiveEnvironmentKeys
tags
requestedCpu, requestedMemoryMb, requestedVramMb
timeoutSeconds, maxRetries, estimatedRuntimeSeconds
scheduledFor, deadlineAt
```

Sensitive keys match case-insensitively on `TOKEN`, `SECRET`, `PASSWORD`, `KEY`, `CREDENTIAL`, `AUTH`. Never send those values to browser. Clone omits them and asks user to re-enter.

### 5.4 Attempts, events, logs, cancel

- Attempts expose safe lifecycle/placement data, not fencing or internal lease details.
- Event payloads are server-side allowlisted/sanitized; never render arbitrary raw JSON.
- Stream is exactly `stdout` or `stderr`; `maxLines` is 1–500.
- Validate canonical artifact path before reading.
- Missing log file returns `available=false`.
- Cancellation is idempotent and returns current resulting state.
- Define cancellable statuses once and contract-test frontend/backend agreement.

---

## 6. Topology, search, activity, and scheduler contracts

### 6.1 Clusters

Add:

```http
GET /api/clusters
GET /api/clusters/{clusterId}
GET /api/clusters/{clusterId}/workers
GET /api/clusters/{clusterId}/jobs?page=0&size=10
```

Cluster detail:

```text
clusterId, name, region, status
totalCpu, totalMemoryMb, totalVramMb
availableCpu, availableMemoryMb, availableVramMb
queueDepth, healthyWorkerCount, runningAttemptCount, workerCount
lastCapacityReportAt, capacityStale, tags
```

Use the scheduler's configured TTL for staleness. Recent jobs remain owner-scoped.

### 6.2 Workers

Add:

```http
GET /api/workers
GET /api/workers/{workerId}
```

Worker detail includes current registry state plus running attempt/job/name, heartbeat, resources, and tags. Return running job identifiers only when that job belongs to current user; otherwise report `Busy`.

### 6.3 Global search

Add:

```http
GET /api/search?q={query}&limit=8
```

Search owner-scoped jobs and global clusters/workers. Require two trimmed characters, cap at 20, debounce 250 ms, cancel stale requests, and return grouped lightweight results. Do not preload all jobs.

### 6.4 Recent activity

Add:

```http
GET /api/activity?limit=20
```

Return sanitized recent `job_events` for current user's jobs, capped at 50. Bell opens list and links to jobs. No hard-coded count or read/unread claim.

### 6.5 Policy visibility

Add read-only:

```http
GET /api/scheduler/policies
```

Return active/available job, cluster, and local policy IDs/descriptions. Selection is configuration-driven, not mutable by ordinary authenticated users:

```text
PULSEGRID_SCHEDULER_JOB_POLICY=fifo
PULSEGRID_SCHEDULER_CLUSTER_POLICY=best-fit
PULSEGRID_SCHEDULER_LOCAL_POLICY=least-loaded
```

Fail startup on unknown policy; never silently fall back.

---

## 7. Realtime isolation and recovery

Main currently broadcasts every event to every socket and allows all origins. Replace it.

Backend:

- authenticate `/ws` through Spring Security session;
- reject unauthenticated/wrong-origin handshakes;
- index sessions by authenticated user UUID;
- extend internal projection row with owner UUID through `job_events → jobs → job_submissions`;
- use owner UUID only for routing, not browser serialization;
- send only to sockets for that owner;
- serialize writes per session or use a safe sending decorator;
- remove failed/closed sessions without logging payload secrets;
- do not silently skip a durable row on projection/serialization failure.

Payload remains UI-safe:

```text
kind, eventId, eventType, jobId, attemptId
jobStatus, attemptStatus, jobName, message
sanitized payload, createdAt
```

Frontend:

- connect only after `/api/auth/me` succeeds;
- exponential reconnect with jitter/cap;
- no permanent connected badge;
- show small banner after meaningful disconnect;
- on reconnect invalidate jobs, activity, clusters, workers, open detail;
- on job event invalidate specific job, attempts, events, activity, lists;
- bounded event-ID deduplication;
- close socket/cancel retries on logout.

Never append WebSocket payloads directly into authoritative query data.

---

## 8. Frontend structure and engineering conventions

Refactor incrementally:

```text
frontend/src/
  api/
    client.ts
    contracts.ts
    auth.ts
    jobs.ts
    topology.ts
    settings.ts
    search.ts
  auth/
    AuthProvider.tsx
    RequireAuth.tsx
    useAuth.ts
  layout/
    AppShell.tsx
    Sidebar.tsx
    Topbar.tsx
  pages/
    LandingPage.tsx
    SignInPage.tsx
    RegisterPage.tsx
    AuthCallbackPage.tsx
    JobsPage.tsx
    JobDetailPage.tsx
    CreateJobPage.tsx
    ClustersPage.tsx
    ClusterDetailPage.tsx
    WorkersPage.tsx
    WorkerDetailPage.tsx
    HistoryPage.tsx
    SettingsPage.tsx
  components/
    StatusBadge.tsx
    DataTable.tsx
    Pagination.tsx
    EmptyState.tsx
    ErrorState.tsx
    ConfirmDialog.tsx
    Tabs.tsx
    Toast.tsx
  hooks/useRealtime.ts
  lib/queryKeys.ts
  lib/status.ts
  lib/format.ts
  lib/draft.ts
```

Add `react-router-dom`; retain TanStack Query. Remove parallel hand-written hash parsing.

### 8.1 API client

One `apiRequest<T>`:

- `credentials: "include"`;
- `Accept: application/json`;
- JSON content type only with JSON body;
- CSRF on unsafe methods;
- shared error envelope parsing;
- `AbortSignal`;
- `undefined` for `204`;
- typed `AuthRequiredError` for `401`;
- no navigation or demo insertion.

Auth coordination owns redirects. On confirmed `401`, clear private query data, close realtime, and navigate to sign-in with validated internal return path.

Use exact camelCase contracts. Delete snake_case compatibility fields after contract migration.

### 8.2 Query keys and routing

Centralize keys for auth, job list/detail/attempts/events/logs, cluster list/detail/workers/jobs, worker list/detail, settings, activity, search, and scheduler policies. Clear every private key on logout.

- Public-only auth pages redirect authenticated users to `/jobs`.
- Protected pages wait for initial auth check.
- Preserve only validated internal return routes.
- Unknown routes/resources show specific 404s.
- Job detail tab lives in URL search params.
- Filters/page/sort live in URL; filter change resets page to zero.

### 8.3 Design, responsive behavior, accessibility

Create CSS tokens for color, spacing, radius, shadow, typography, focus, status.

Required:

- semantic HTML;
- keyboard-accessible menus, dialogs, tabs, tables, palette;
- focus trap/restoration for modals;
- visible `:focus-visible`;
- labels and validation associations;
- `aria-live` for form/toast feedback;
- status text/icon, never color alone;
- practical 44px touch targets;
- reduced-motion support;
- mobile list/card alternatives for wide tables;
- no page overflow at 320, 768, 1280, 1440px;
- WCAG AA contrast.

---

## 9. Page-by-page functional requirements

### 9.1 Jobs

Real controls: debounced search; status/region/priority/date filters; clear; allowlisted sort; server pagination; New Job; row navigation; accessible action menu.

Columns:

```text
Name, Status, Placement, Priority, Created/Queued, Duration, Actions
```

Actions are View, Clone, and confirmed Cancel only when cancellable.

### 9.2 Job detail

Tabs:

```text
Overview, Configuration, Resources, Attempts, Metrics, Logs, Events
```

- Overview: safe job ID copy, lifecycle times/timeline, actual placement, retry/dead-letter information.
- Configuration: image, command, redacted environment, tags, region policy, priority, timeout/retries, estimate, schedule, deadline.
- Resources: requested values and persisted assignment/allocation only.
- Attempts: state, placement, duration, exit, safe reason, artifacts; selection drives logs/metrics.
- Metrics: elapsed, peak memory/VRAM, exit code, attempt/retry counts; no fake time series.
- Logs: attempt/stream, bounded refresh, active-only auto-refresh, copy; no download without endpoint.
- Events: safe summary; no raw internal payload.

Cancel and Clone follow owner/redaction rules. Duplicate cancel is harmless.

### 9.3 Create job

Four steps:

1. Basics: name, image, command, environment rows, tags.
2. Resources: CPU, memory, VRAM, estimated runtime.
3. Execution: priority, timeout, retries, region mode, preferred region, schedule, deadline.
4. Review and submit.

Rules:

- no duplicate environment/tag keys; trim empty rows;
- `ANY` disables preferred; `REQUIRE` requires it;
- regions come from API;
- defaults apply only without draft/clone;
- validation mirrors backend/admission;
- map backend field errors;
- no `userId`.

Draft is versioned `sessionStorage`, has Save/Clear, restore prompt, clone seed, secret omission warning, and clears after success.

### 9.4 Clusters

List has search/region/status/capacity, clear, and client pagination over small topology. Show name, region, status, workers, available CPU/memory, running attempts, last report. Mark stale data.

Detail tabs: Overview, Workers, Capacity, Recent Jobs. No Events or Drain without APIs.

### 9.5 Workers

List has search/region/cluster/status/availability, clear, client pagination. Show name, topology, health, CPU/memory utilization, busy state, heartbeat. Handle zero/missing totals.

Detail shows health/freshness, resources, tags, and owner-visible job link. Another user's job is only `Busy`. No drain/restart controls.

### 9.6 History

Reuse job endpoint with `SUCCEEDED`, `FAILED`, `CANCELLED`, `TIMED_OUT`, `DEAD_LETTER`. Support search/status/region/date/sort/pagination. Row goes to job detail. Clone/Open Logs are real links.

### 9.7 Settings

Sections:

```text
Profile
Job Defaults
Diagnostics
```

Profile edits display name; email read-only. Defaults persist four supported fields. Cancel restores server state. Diagnostics shows API reachability, realtime state, active scheduler policies without permanent `System healthy`.

Remove Notifications, Appearance, and API Access.

### 9.8 Loading, empty, error

Every data page has stable loading, meaningful empty, retryable error, not-found, and auth handling. Backend failure shows explicit service error and never demo operational data.

---

## 10. Canonical Milestone 14: scheduler policies

PR #2 delivered FIFO, best-fit cluster, and least-loaded worker. Complete:

- priority selection with starvation aging;
- shortest-job-first from `estimatedRuntimeSeconds`;
- deadline/least-slack from `deadlineAt` and estimate;
- best-fit local placement;
- spread local placement.

Requirements:

- deterministic ordering and explicit tie-breakers;
- pure policy logic without locks/I/O;
- documented missing estimate/deadline fallback;
- `REQUIRE` never leaves region; `PREFER` fallback explicit;
- stale/unhealthy/draining/non-fitting candidates excluded;
- identity visible in policy endpoint and structured decision logs;
- FIFO remains default.

Do not add Adaptive/ML; label it future work.

---

## 11. Canonical Milestone 15: observability and hardening

### 11.1 Metrics

Micrometer metrics:

- queued/due jobs;
- scheduler decisions by result/policy;
- placement outcomes;
- running attempts;
- worker freshness/status;
- capacity age;
- cancellation, retries, dead letters;
- outbox pending/failures/lag;
- execution duration/result;
- realtime sessions/delivery failures/projection lag;
- key API latency/errors without user/job IDs as labels.

Avoid unbounded labels. Prometheus is explicit/local-only.

### 11.2 Failure simulation

No public destructive UI. Add documented dev/test scenarios via Compose and `pulsegrid.ps1`:

- broker outage during outbox publish;
- worker stop during attempt;
- expired lease/recovery;
- duplicate placement/run/lifecycle;
- stale capacity;
- cancellation race;
- missing artifacts;
- backend restart with persisted sessions;
- WebSocket disconnect/reconnect.

Any dev-only endpoint is disabled by default, local-profile-only, authenticated, and excluded from production config.

### 11.3 Database-backed tests

The PR #2 audit called out over-mocked JDBC coverage. Add Testcontainers PostgreSQL tests for owner-scoped SQL, scheduler locking/active-attempt invariant, placement/capacity, lifecycle/fencing, cancellation, recovery, auth/session/email uniqueness, and Flyway upgrade. Keep pure policies container-free.

### 11.4 Documentation

Update:

- `README.md`: auth, CSRF/proxy, local run, trusted-workload warning, smoke flow, correct migration layout;
- `.env.example`: every property and safe default;
- `docs/architecture.md`: sessions, authorization, filtered realtime, policy config;
- `docs/database-schema.md`: V3/V4;
- `docs/failure-modes.md`: auth/session/realtime/Docker trust;
- `docs/scaling-notes.md`: Spring Session, WebSocket fan-out, single-control-plane projection cursor;
- `docs/event-topics.md` only if contracts change.

---

## 12. Configuration

```text
PULSEGRID_REGISTRATION_ENABLED=true
PULSEGRID_SESSION_COOKIE_NAME=pulsegrid_session
PULSEGRID_SESSION_TIMEOUT=12h
PULSEGRID_COOKIE_SECURE=false
PULSEGRID_ALLOWED_ORIGINS=http://localhost:5173

PULSEGRID_OAUTH_GOOGLE_ENABLED=false
GOOGLE_CLIENT_ID=
GOOGLE_CLIENT_SECRET=
PULSEGRID_OAUTH_GITHUB_ENABLED=false
GITHUB_CLIENT_ID=
GITHUB_CLIENT_SECRET=

PULSEGRID_SCHEDULER_JOB_POLICY=fifo
PULSEGRID_SCHEDULER_CLUSTER_POLICY=best-fit
PULSEGRID_SCHEDULER_LOCAL_POLICY=least-loaded

PULSEGRID_EXECUTION_ALLOWED_IMAGE_PATTERNS=
PULSEGRID_FAILURE_SIMULATION_ENABLED=false
PULSEGRID_ACTUATOR_PROMETHEUS_ENABLED=false
```

Document empty image allowlist behavior. Prefer deny-unconfigured outside local development; never differ silently between admission and worker. Compose passes auth/session/origin config. Production-like examples set secure cookies and disable open registration.

---

## 13. Test and verification plan

### 13.1 Backend

Auth/security:

- register/login/logout/me/options;
- duplicate case-insensitive email;
- generic invalid credentials;
- password boundaries and registration disabled;
- CSRF on every mutation;
- session fixation and JDBC persistence;
- OAuth disabled/provider-subject/verified-email behavior;
- WebSocket auth/origin.

Authorization:

- user A cannot list/read/search/cancel/tail/observe user B jobs;
- user A receives no user B realtime event;
- worker detail hides user B job;
- ownership misses return `404`.

API:

- filter/sort/stable pagination/invalid bounds;
- actual placement;
- environment/event redaction;
- log stream/path/limit;
- settings/profile;
- cluster staleness;
- activity/search caps.

Policies/metrics:

- deterministic fallback/tie-breakers;
- unknown policy fails startup;
- metrics use bounded labels.

### 13.2 Frontend/Playwright

Use Playwright for mocked contract coverage and full-stack flow. Add `@axe-core/playwright`.

Required:

1. Personal-project landing, no commercial clutter.
2. OAuth buttons hidden when disabled.
3. Register, login error, protected redirect, refresh, logout.
4. CSRF on mutations.
5. No demo data after API failure.
6. Jobs URL filters, pagination, actions.
7. Create validation/defaults/draft/clone secret omission/submit.
8. Detail tabs, attempts, bounded logs, events, metrics, cancel.
9. Cluster/worker filters/details, stale and busy privacy.
10. History and deep links.
11. Profile/settings Save/Cancel.
12. Search keyboard: Ctrl/Cmd+K, arrows, Enter, Escape.
13. Recent activity real empty/data, no fake count.
14. Realtime invalidate/disconnect/reconnect/logout.
15. Keyboard/focus/dialog/tab/menu behavior.
16. No overflow at target widths.
17. No serious/critical Axe violations on key routes.

Do not depend on public OAuth in E2E.

### 13.3 Commands

Backend from `backend`:

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-21'
$env:Path="$env:JAVA_HOME\bin;$env:Path"
mvn test
mvn -q -DskipTests package
```

Frontend:

```powershell
cd frontend
npm ci
npm run build
npm run test:e2e
```

Root:

```powershell
git diff --check
docker compose config --quiet
docker compose up --build
```

Manual smoke:

1. clean DB migrates through V4;
2. register and remain authenticated across refresh;
3. submit trusted image job and observe lifecycle;
4. inspect attempts, safe events, logs;
5. cancel long job;
6. clone without secrets;
7. confirm history/settings;
8. second user cannot see first user's jobs/events;
9. backend restart preserves session behavior;
10. WebSocket reconnect recovers via REST;
11. backend outage produces explicit UI error, no demos.

If Docker, OAuth credentials, or external service is unavailable, record exactly what was not run.

---

## 14. Delivery sequence and phase gates

### Phase 0 — contract freeze

- branch from refreshed `origin/main`;
- record pre-existing worktree changes;
- add this plan;
- define error/page/auth contracts;
- add failing contract tests before broad refactor.

Gate: baseline backend tests, frontend build, diff check, Compose config.

### Phase 1 — migration, auth, sessions, CSRF

- V3, dependencies/config;
- local auth and OAuth gating;
- JDBC sessions/CSRF;
- profile/settings;
- security tests.

Gate: register/login/me/logout/refresh work; mutation fails without CSRF.

### Phase 2 — authorization and realtime

- typed principal;
- remove public `userId`;
- owner-scope every job path;
- secure/filter WebSocket;
- cross-user tests.

Gate: no HTTP/search/activity/worker/realtime leak.

### Phase 3 — API read models

- paginated jobs;
- placement/detail/redaction;
- cluster/worker detail;
- search/activity/policy metadata;
- DB-backed tests.

Gate: stable documented API exercised against PostgreSQL.

### Phase 4 — frontend foundation/auth

- router/file split;
- API/CSRF/auth clients;
- query keys/cache clearing;
- protected shell/auth/OAuth callback;
- delete demo fallback and hard-coded user.

Gate: protected auth/navigation works and API failure never renders demos.

### Phase 5 — jobs/create/detail

- jobs list;
- wizard/drafts/clone;
- all detail tabs;
- logs/events/metrics/cancel.

Gate: full user job workflow, no inert controls.

### Phase 6 — topology/history/shell/settings

- cluster/worker views;
- history;
- search/activity;
- profile/defaults/diagnostics;
- responsive/accessibility.

Gate: all routes/controls real and privacy-safe.

### Phase 7 — canonical Milestone 14

- V4/deadline UI;
- remaining policies;
- selection config/metadata;
- deterministic tests.

Gate: baseline policy set complete; FIFO default; ML deferred.

### Phase 8 — canonical Milestone 15

- metrics;
- execution/image hardening;
- failure scenarios;
- Testcontainers gaps;
- docs;
- full verification.

Gate: Definition of Done satisfied.

Keep commits phase-scoped. Do not combine auth schema, frontend rewrite, and policy algorithms in one review unit.

---

## 15. Definition of Done

- [ ] Landing matches personal-project direction.
- [ ] Register/login/logout/refresh and configured OAuth work.
- [ ] CSRF enabled and exercised.
- [ ] Sessions are server-side and PostgreSQL-backed.
- [ ] Protected routes require auth.
- [ ] Submission ownership derives from principal.
- [ ] Every job read/action/search/activity/realtime path is owner-scoped.
- [ ] Worker detail cannot leak another user's job.
- [ ] No protected demo data or fallback remains.
- [ ] Jobs use server filters/stable sort/pagination.
- [ ] Actual placement is truthful.
- [ ] Environment/event/log outputs are bounded/sanitized.
- [ ] Create, clone, cancel, logs, settings, search, activity work.
- [ ] Clusters, workers, history, detail routes use real data.
- [ ] WebSocket origin/auth/ownership/reconnect work.
- [ ] No permanent health/connected pill.
- [ ] No fake badge, menu, tab, link, or button.
- [ ] API Access, password reset, remember-me, themes, notification preferences absent.
- [ ] Priority-aging, SJF, least-slack, best-fit, spread implemented/tested.
- [ ] Adaptive/ML explicitly deferred.
- [ ] Bounded Micrometer metrics exist.
- [ ] Failure/recovery scenarios reproducible/documented.
- [ ] Docker trust boundary/image policy explicit.
- [ ] Key routes pass keyboard, contrast, Axe, responsive checks.
- [ ] Flyway upgrade and DB repository tests pass.
- [ ] Backend/package, frontend/E2E, diff, Compose config pass.
- [ ] Manual smoke complete or unavailable steps recorded.

---

## 16. Explicit deferrals

Not missing work:

- password reset, remember-me, email change/verification;
- API tokens;
- notification delivery/read state/preferences;
- dark mode;
- cluster/worker mutation;
- log download;
- metrics dashboard;
- runtime policy mutation by ordinary users;
- Adaptive/ML, benchmarks, fair-share, quotas, backfilling;
- object storage, Kubernetes, distributed tracing;
- multi-control-plane leader election, microservice extraction;
- untrusted multi-tenant container execution.

Do not leave UI affordances for deferred features.

---

## 17. Final handoff instruction

Implement phase by phase on refreshed GitHub main. Preserve distributed-state invariants and focused package boundaries. Prefer small reviewable changes and PostgreSQL-backed contract tests over speculative abstractions. Work is complete only when authenticated users can submit and observe real jobs, safely inspect only their lifecycle data, browse truthful shared topology, recover realtime state from REST, use every visible control, and exercise the remaining canonical policies/observability without implying production-grade sandbox security.

For the implementation already present in the 2026-07-13 working tree, execute `docs/PULSEGRID_FINAL_COMPLETION_AUDIT_AND_ACTION_PLAN.md` before closing this plan. Its work packages A–G and final Definition of Done supersede any earlier claim that a phase is complete.
