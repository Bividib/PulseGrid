# PulseGrid runtime workflow and UI rebuild plan

**Audience:** implementation Codex session

**Audit date:** 2026-07-16

**Repository baseline observed:** `main` / `origin/main` at `9868ce4`

**Primary product authority:** `IMPLEMENTATION.md`

**Purpose:** restore a proven end-to-end job workflow, make broker/message upgrades safe, and reconstruct the authenticated dashboard from the supplied reference images without regressing the working landing, registration, password login, or OAuth flows.

This document is the active implementation plan for this work. Earlier completion documents are historical evidence, not proof that the current release is complete.

---

## 1. Outcome and non-negotiable order

The implementation is complete only when all of the following are true:

1. A clean or upgraded local stack starts without message-instantiation errors.
2. A real authenticated `POST /api/jobs` using a known-good container command reaches `SUCCEEDED` through PostgreSQL, Solace, a worker, Docker, lifecycle events, and persisted logs.
3. A deliberately failing workload still retries and reaches the expected terminal state without resource/container leaks.
4. All backend, frontend build, mocked browser, accessibility, and live full-stack gates pass.
5. The protected UI matches the structure, density, hierarchy, and polish of the five unique reference designs.
6. The desired operational features—drain/resume, worker restart, dashboard notifications/preferences, themes, log download, runtime policy mutation, and metrics time-series—work end to end rather than existing as mock controls.

Execute the work packages in this document in order. Runtime correctness gates the UI rebuild. Do not hide a failing lifecycle beneath frontend polish.

---

## 2. Guardrails

- Read `.agents/AGENTS.md`, `IMPLEMENTATION.md`, and this document before editing.
- Preserve PostgreSQL as durable truth and keep WebSocket messages advisory.
- Preserve owner scoping, CSRF, session security, OAuth behavior, image allowlists, fencing, idempotency, bounded logs, and error redaction.
- Do not modify released Flyway migrations. Add a migration only if a proven schema requirement cannot be met by current tables; no migration is currently expected for the planned UI.
- Do not purge PostgreSQL, Solace volumes, jobs, users, or artifacts as a shortcut to passing an upgrade test.
- Do not weaken `EventEnvelope` invariants or silently invent IDs for durable commands.
- Do not ship visual-only health, notification, capacity, metrics, event, drain, restart, download, theme, or policy controls. These are valid product features, but each must be backed by a functioning, authorized contract and tests before its control is enabled.
- Cluster drain, worker restart, dashboard notification preferences, light/dark/system themes, bounded log download, runtime scheduler-policy mutation, and metrics time-series are explicitly in scope through work package H. API tokens remain excluded.
- Keep the working public landing/authentication design. Only targeted correctness, accessibility, and shared-token changes are in scope there.
- Frontend changes may use Vite hot reload. Backend changes cannot: the local script launches packaged JARs, so use one coordinated transactional restart after backend packages are rebuilt.

---

## 3. Evidence-backed current state

### 3.1 Runtime findings

At audit time:

- PostgreSQL and Solace were running.
- `/actuator/health` returned `UP`.
- Both clusters and all five configured workers were durably `HEALTHY` with fresh capacity reports.
- The current submitted job `b5b44f7d-9ea5-426f-8bc3-f1e47d8f4490` reached `DEAD_LETTER` after two failed attempts.
- Both attempts were routed and assigned to `worker-am-a`; the scheduler, placement, worker command, lifecycle, retry, and dead-letter path all executed.
- The submitted image was `python:3.12` and the submitted command was `print("hello world")`.
- Both attempt stderr files contain `sh: 1: Syntax error: word unexpected (expecting ")")` and exit code `2`.

The dead-letter outcome was therefore not caused by failed scheduling. The UI accepted a Python expression where the worker contract expects a shell command. A valid equivalent is `python -c "print('hello world')"`; the canonical smoke workload remains `alpine:3.20` with `echo <unique-marker>`.

### 3.2 Event-envelope failure root cause

The control-plane startup log contains:

```text
WorkerHeartbeatConsumer.consume
ValueInstantiationException: Cannot construct EventEnvelope, problem: eventId
Caused by NullPointerException: eventId
```

Git history proves the compatibility boundary:

- Before commit `a17e298`, `HeartbeatPublisher` wrote a bare legacy `WorkerHeartbeatEvent` directly to the heartbeat topic.
- At `a17e298`, heartbeats were wrapped in `EventEnvelope` and the heartbeat payload schema gained durable UUID identity, session/name, and total-resource fields.
- The desktop retained the Solace data volume across that upgrade.
- The current consumer assumes every queued heartbeat is a current `EventEnvelope<WorkerHeartbeatEvent>`, so legacy queued JSON is interpreted as an envelope with null metadata and fails in the record constructor.

The Solace audit also found a large persistent backlog on `q.pulsegrid.metrics` while the shared DLQ was empty. Heartbeats are replaceable snapshots and must not accumulate indefinitely across disconnected consumers or code upgrades.

### 3.3 Automated baseline

Commands run during the audit:

| Check | Result |
|---|---|
| `frontend/npm run build` | Pass |
| `frontend/npm run test:e2e` | Fail: 26 passed, 2 failed |
| `backend/mvn test` | Fail: 140 tests, 1 failure, 1 skipped; worker reactor skipped |
| `backend/mvn -pl worker-agent -am test` | Pass: common 9, worker 17 |
| `docker compose config --quiet` | Pass |

Current independent failures:

1. `ReleaseBoundaryPostgresIntegrationTest.concurrentFirstOAuthLoginCreatesOneUserAndOneProviderLink` fails because concurrent normalized-email inserts can conflict on `users_email_key` while `createOAuth` targets the separate `lower(email)` conflict path.
2. The landing-page wiring test reports serious WCAG color-contrast failures in the miniature dashboard preview on desktop and mobile.

These failures are release work even though OAuth works in ordinary manual use and the landing page is visually acceptable.

---

## 4. Reference-image audit and design authority

There are eight files under `images`, but only five unique designs. The following pairs are byte-identical (same SHA-256), despite punctuation differences in their filenames:

- `(1).png` and `(1.png`
- `(2).png` and `(2.png`
- `(3).png` and `(3.png`

All files are 1672 × 941. Use these five unique screens as the visual source of truth:

1. `(1).png`: Jobs list.
2. `(2).png`: Job detail overview.
3. `(3).png`: Create Job, Resources step.
4. `(4).png`: Clusters list.
5. `(5).png`: Cluster detail overview.

### 4.1 Shared visual language to reproduce

- Fixed light sidebar with grid logo, icon navigation, active mint state, system summary, and quick statistics.
- Sticky top bar with global search, real system/realtime status, activity entry point, and signed-in user identity.
- Navy typography, restrained green accent, off-white background, white panels, thin cool-gray borders, subtle shadows, and compact radii.
- Clear page title/subtitle/action header.
- Dense but readable operational tables with row icons, status chips, progress bars, filters, sorting, pagination, and contextual actions.
- Cards are information layouts, not blank containers around a few words.
- Consistent spacing and alignment across headings, controls, cards, tables, and metadata.
- Use responsive reflow, not scaled-down desktop typography.

### 4.2 Current Create Job defects visible in the supplied screenshot

- `fieldset` legends visibly collide with panel borders and sit outside the card rhythm.
- All four stages are expanded into one very tall page instead of functioning as a wizard.
- Basics is forced into five equal columns, making labels wrap and unrelated controls compete for width.
- `python:3.12` is only low-contrast placeholder text, but it resembles an entered value.
- Image and command semantics are unexplained; a Python expression appears valid even though the worker runs a shell command.
- Environment and tags are raw multiline editors with no parsing affordance, validation visibility, or suggestions.
- Review is a single sentence rather than a meaningful confirmation step.

### 4.3 Truthfulness rules when following the references

- The reference health/WebSocket chips may be reproduced only with real state. Otherwise show a truthful reconnect/error state.
- Reproduce the numeric notification badge only after work package H adds durable owner-scoped notifications, unread state, and preferences. Existing recent activity can be used before then as activity, not mislabeled as unread notifications.
- Do not reproduce cluster drain or unsupported event actions until matching authenticated APIs and tests exist.
- Capacity gauges and lifecycle timelines may be derived from current snapshots/timestamps. Time-series charts become valid after work package H adds bounded collection, retention, query, empty-state, and sampling semantics; never fabricate missing samples.
- Regions in this project are `eu` and `am`; do not hard-code fictional cloud regions from the mockups.

---

## 5. Work package A — messaging upgrade safety and poison-message handling

**Priority:** P0

**Goal:** an upgraded machine with a retained broker volume starts cleanly, current messages remain strict, and obsolete heartbeat snapshots cannot poison or fill a queue.

### A1. Add an explicit message-decoding boundary

Touch:

- `backend/common/src/main/java/com/pulsegrid/common/events/EventEnvelope.java`
- a focused shared decoder/exception under `backend/common/.../messaging` if needed
- `WorkerHeartbeatConsumer`
- `ClusterPlacementCommandConsumer`
- `WorkerCommandConsumer`
- their focused tests

Requirements:

- Parse top-level JSON shape before constructing a strict record.
- Classify malformed JSON, missing envelope metadata, unsupported version/type, and invalid typed payload separately.
- Preserve non-null `eventId`, correlation ID, timestamp, version, type, and payload requirements for all current envelopes.
- Never synthesize a random ID for durable command/lifecycle messages.
- Never log payload values, environment values, commands, credentials, or full message bodies on decode failure.
- Log safe context: destination, JMS message ID/correlation ID where available, declared message type/version, delivery/redelivery count, body length/hash, and missing top-level field names.

### A2. Drain the known legacy heartbeat shape safely

The bare pre-`a17e298` heartbeat cannot be promoted to the current durable identity/session schema without inventing data. Treat it as an obsolete replaceable snapshot:

- Detect the known bare legacy heartbeat shape on `q.pulsegrid.metrics`.
- Record a bounded deprecation warning/metric.
- Acknowledge and discard it without invoking the registry.
- Continue processing current enveloped heartbeats.
- Do not apply this compatibility discard to job, placement, run, cancellation, or lifecycle queues.

Add fixtures for:

- current enveloped heartbeat;
- actual legacy bare heartbeat field shape from Git history;
- malformed JSON;
- current envelope missing `eventId`;
- unsupported version/type.

### A3. Give listener failures structured behavior

Touch both `JmsMessagingConfig` classes.

- Install a shared, safe listener error handler instead of Spring's generic “no ErrorHandler has been set” warning.
- Preserve broker redelivery/dead-letter behavior for current malformed durable messages.
- Ensure the log distinguishes a retryable handler failure from a permanent contract failure.
- Add tests proving a domain handler is not called after decode/type/version rejection.

### A4. Make heartbeats ephemeral/bounded

Touch:

- `HeartbeatPublisher`
- worker JMS configuration if a dedicated template is appropriate
- `infra/solace/bootstrap.sh`
- messaging/bootstrap tests or a documented SEMP verification

Requirements:

- Publish heartbeats with short expiry/non-persistent semantics appropriate for replaceable snapshots.
- Configure `q.pulsegrid.metrics` to honor heartbeat expiry so a disconnected control plane does not replay hours of stale health.
- Keep durable commands and lifecycle events persistent.
- Make Solace bootstrap idempotently update an existing queue.
- Verify current heartbeats continue updating registry freshness and capacity.

### A5. Acceptance gate

- Restart against the existing Solace volume; no `EventEnvelope` NPE occurs.
- Legacy heartbeat count drains without touching the registry.
- Current workers become fresh within two heartbeat intervals.
- `q.pulsegrid.metrics` reaches a stable low depth rather than growing continuously.
- A deliberately malformed current command follows bounded redelivery/DLQ policy and never reaches execution.
- Focused tests and `mvn test` pass.

---

## 6. Work package B — OAuth concurrency and release baseline

**Priority:** P0

**Goal:** restore a completely green backend reactor before feature work.

Touch:

- `OAuthAccountService`
- `AuthUserRepository`
- relevant V3 constraints only through repository logic; do not edit V3
- `ReleaseBoundaryPostgresIntegrationTest`

Requirements:

- Normalize email once before persistence.
- Make concurrent first login converge on one user and one provider link regardless of whether PostgreSQL detects the ordinary unique email constraint or the case-insensitive unique index first.
- Prefer `INSERT ... ON CONFLICT DO NOTHING` followed by a normalized lookup, or an equally clear concurrency-safe transaction; do not catch and ignore arbitrary duplicate-key exceptions.
- Preserve the rule that an existing provider subject wins and verified normalized-email linking is safe.
- Run the concurrency test repeatedly to expose flakiness.

Gate:

```powershell
cd backend
mvn -Dtest=ReleaseBoundaryPostgresIntegrationTest test
mvn test
```

The full reactor must run the worker module rather than skip it.

---

## 7. Work package C — job-submission contract and usable creation flow

**Priority:** P0 functional UX

**Goal:** prevent the specific command misunderstanding and replace the current all-at-once form with the reference wizard.

### C1. Clarify container image semantics

The input is an OCI/Docker image reference, not necessarily a web URL. Label it **Container image** and explain accepted forms:

```text
alpine:3.20
python:3.12-slim
ghcr.io/owner/image:tag
registry.example.com/team/image@sha256:...
```

- Use a visible example/helper below the input, not ghost text that resembles a value.
- Mirror the backend image allowlist and safe length/shape validation where practical.
- Do not perform an untrusted registry pull merely to validate the form.
- Offer known-good presets only as optional examples, never as hidden defaults.

### C2. Clarify command semantics

- Label it **Shell command**.
- Explain that the worker executes it through the container shell.
- Show image-aware examples when a known preset is chosen:
  - Alpine: `echo pulsegrid-ok`
  - Python: `python -c "print('pulsegrid-ok')"`
- Preserve arbitrary trusted commands; do not silently prepend `python`, rewrite quoting, or pretend to validate image-specific syntax server-side.
- Review step must display the exact command that will run.

### C3. Replace the environment textarea with `.env` import plus editable rows

- Add an accessible `.env` file picker/drop zone.
- Parse the file entirely in the browser; do not upload a raw file or retain its filename/path on the server.
- Support comments, blank lines, `KEY=value`, single/double-quoted values, CRLF/LF, duplicate-key errors, and a reasonable size/row limit.
- Display parsed key/value rows with add/remove/edit controls.
- Mask likely secret values in the review step and keep existing server-side redaction/clone omission.
- Keep a small advanced paste/import option for users without a file.
- Add parser unit tests with Windows CRLF and quoted values.

### C4. Replace tag textarea with a chip combobox

- Keep tags as `Record<string,string>` in the API.
- Provide common keys such as `project`, `purpose`, `workload`, `environment`, `team`, and `tier`.
- Add an owner-scoped suggestion endpoint that aggregates bounded distinct keys/values from the authenticated user's prior job submissions. Never leak another user's tags.
- Permit a custom key/value after validation; suggestions are not a restrictive enum.
- Render selected tags as removable chips and reject duplicate keys.

Suggested backend additions:

```text
GET /api/jobs/tag-suggestions?query=&limit=
```

### C5. Implement the four-step wizard

Rebuild `CreateJobPage` into:

1. Basics — name, container image, shell command, environment, tags.
2. Resources — CPU, memory, optional VRAM, estimated runtime.
3. Execution — priority, timeout, retries, region mode/preference, schedule, deadline.
4. Review — grouped summary, warnings, back/edit, draft, submit.

Requirements:

- Only one step panel is active.
- Step navigation validates the current step.
- Error summary links/focuses the invalid field.
- `ANY` disables region; `REQUIRE` requires one.
- Deadline/schedule relationships are validated before submit and by the backend.
- Defaults apply only when no draft or clone owns the field.
- Draft schema is versioned and has a restore/discard prompt.
- Clone still omits sensitive values and requires re-entry.
- Backend field errors are mapped to fields.
- The current legend/border collision must disappear; use headings inside cards, not styled native legends across card borders.

### C6. Tests

- Parser tests for `.env` and tags.
- Mocked Playwright for step validation, keyboard flow, draft restore, clone redaction, tag suggestions, env import, and API error mapping.
- Responsive screenshots at 1672×941, 1440×1000, tablet, and mobile.
- Axe checks on every step.

---

## 8. Work package D — prove the main vertical slice

**Priority:** P0 release gate

**Goal:** demonstrate the application actually performs its central purpose.

### D1. Extend the live test rather than inventing another harness

Use `frontend/tests-live/full-stack.spec.ts` as the canonical browser/API smoke. Keep its disposable local accounts and unique marker approach.

Happy-path payload:

```json
{
  "name": "live-success-<runId>",
  "image": "alpine:3.20",
  "command": "echo pulsegrid-live-ok-<runId>",
  "regionMode": "ANY",
  "requestedCpu": 1,
  "requestedMemoryMb": 128,
  "priority": 0,
  "timeoutSeconds": 60,
  "maxRetries": 0,
  "environment": {},
  "tags": { "e2eRun": "<runId>" }
}
```

Assert:

- POST returns `202` and a durable job ID.
- Lifecycle reaches `SUCCEEDED` within the bounded timeout.
- Exactly one successful attempt has cluster and worker placement.
- Ordered durable events cover queued, routed, assigned, started, completed.
- Outbox rows for the flow are `PUBLISHED`.
- stdout contains the unique marker.
- requested capacity is released.
- no execution container for the attempt remains.
- refresh and a new REST read still show `SUCCEEDED`.
- second user receives `404`/no search/activity/realtime leakage.

### D2. Add one deliberate failure flow

Submit `alpine:3.20` with `exit 7` and a small retry count. Assert retry/backoff, terminal `DEAD_LETTER` (or canonical configured terminal result), persisted safe reason/exit code, released capacity, and no container leak.

### D3. Startup test

After backend changes:

1. Stop using `pulsegrid.ps1 stop`.
2. Start using `pulsegrid.ps1 start` without `-SkipBuild`.
3. Verify the transactional script's operation log, all managed PIDs, both containers, worker freshness, ports, and health.
4. Run the live suite.
5. Stop once and prove no managed processes/containers remain.
6. Start again and prove upgrade/restart behavior is repeatable.

Do not use a database or broker-volume reset to make this test pass.

---

## 9. Work package E — frontend design foundation and shell

**Priority:** P1 after the vertical slice

**Goal:** create reusable visual primitives so page work converges on one design instead of adding one-off CSS.

### E1. Refactor the frontend structure

Suggested additions:

```text
frontend/src/components/ui/
  Button.tsx
  Card.tsx
  StatusBadge.tsx
  EmptyState.tsx
  ProgressBar.tsx
  Tabs.tsx
  Field.tsx
  SelectMenu.tsx
frontend/src/components/data/
  DataTable.tsx
  Pagination.tsx
  FilterBar.tsx
frontend/src/components/jobs/
frontend/src/components/topology/
frontend/src/styles/
  tokens.css
  shell.css
  components.css
  pages.css
```

Do not introduce a component framework or global state library solely for this redesign. React Query and existing router state are sufficient.

### E2. Tokenize the reference design

- Color, typography, spacing, radius, border, elevation, focus, status, and layout tokens.
- Minimum 4.5:1 normal-text contrast and visible focus styles.
- Desktop reference canvas 1672×941, while remaining usable at 1440, 1024, 768, and 390 widths.
- Dense tables must scroll or reformat intentionally; no page-level horizontal overflow.
- Reduced-motion behavior remains supported.

### E3. Shell behavior

- Preserve the sidebar, the strongest current area, while aligning it with the reference spacing/iconography.
- Add real quick statistics through a bounded authenticated summary endpoint; never hard-code counts.
- Keep global search and activity.
- Display realtime status from the existing socket state.
- If adding system health, expose a safe authenticated summary endpoint and distinguish API health from full distributed-stack health.
- Keep the user menu/sign-out accessible.
- Add the unread notification count only with the durable notification/read-state contract in work package H.

Suggested API:

```text
GET /api/dashboard/summary
```

Return only real bounded counts/state, with job counts owner-scoped.

### E4. Accessibility blocker

Fix the public landing miniature-dashboard contrast failures without redesigning the landing page. Both failing desktop/mobile tests must pass before protected visual snapshots are accepted.

---

## 10. Work package F — page-by-page dashboard reconstruction

### F1. Jobs list — reference `(1).png`

Current backend already supports query, multiple statuses, region, priority, created range, paging, size, and allowlisted sort. Wire all of it.

- Debounced search.
- Status, region, priority, date range, clear filters.
- URL-owned filter/sort/page state.
- Name/ID, status chip, actual/preferred placement, priority, created/queued time, computed duration, actions.
- Row navigation and accessible menu for View, Clone, and Cancel when cancellable.
- Proper loading skeleton, empty filtered state, API error, and pagination.
- No checkboxes/bulk actions until a real bulk API exists.

### F2. Job detail — reference `(2).png`

- Rich header: back link, name, status, safe copy ID, placement, priority, created time, Clone, Cancel, Open Logs.
- Overview timeline derived from durable timestamps/events; represent retry/dead-letter branches truthfully.
- Summary card, attempts card, related cluster/worker links, and bounded log preview.
- Keep Configuration, Resources, Attempts, Metrics, Logs, Events tabs, but make each useful.
- Select attempts by explicit attempt number; do not rely on array `.at(-1)` ordering.
- Logs need attempt and stdout/stderr selection, bounded refresh/copy, and clear unavailable state.
- Metrics show only persisted measurements (elapsed, peak memory/VRAM, exit code, retries), not invented charts.
- Events show safe summaries, not raw payloads.

### F3. Clusters list — reference `(4).png`

- Search, region, status, capacity filters, clear, client pagination over small topology.
- Table columns: name, region, status, workers, available CPU, available memory, running jobs/attempts, last capacity report.
- Capacity progress bars with absolute and percent values, including safe zero/missing-total handling.
- Prominent stale capacity state.
- Row and View action open detail.

### F4. Cluster detail — reference `(5).png`

Wire existing `/api/clusters/{id}/workers` and `/api/clusters/{id}/jobs`.

- Header with name, region, real health/freshness, worker count, last report.
- Tabs: Overview, Workers, Capacity, Recent Jobs. Add Events only after a real contract exists.
- Capacity card with CPU/memory/VRAM gauges and last report.
- Worker-health breakdown and accessible donut/summary; include text/table equivalent.
- Recent owner-visible jobs with status, duration, and links.
- Worker table with health, busy state, and utilization.
- Add the reference **Drain Cluster** action through work package H. Until its endpoint, authorization, confirmation, progress state, scheduling exclusion, and recovery behavior pass, keep the control absent or explicitly disabled as unavailable in the current build.

### F5. Workers

No separate reference exists; extrapolate the cluster table/detail system.

- List filters: search, region, cluster, health, availability.
- Columns: identity, cluster/region, health/freshness, CPU, memory, busy/available, last heartbeat.
- Detail: resource gauges, heartbeat/session metadata, tags, cluster link, and current workload state.
- Show a current job link only when it is owned by the signed-in user; otherwise show only `Busy`. Add an owner-aware worker detail read model if required.
- Add drain/restart actions through work package H, including supervisor behavior for both native Windows workers and Compose workers. Do not label a registry reset or heartbeat refresh as a worker restart.

### F6. History

- Reuse Jobs with terminal-status defaults.
- Preserve search, status, region, date, sort, paging, detail, clone, and log deep links.
- Make dead-letter reason and retry count discoverable without dumping internal errors in the table.

### F7. Settings

No separate reference exists; extrapolate the same panel hierarchy.

- Profile card with avatar/initials, display name, read-only email, Save/Cancel feedback.
- Job Defaults card with explanatory region mode, preferred region, timeout, retries.
- Diagnostics cards for API reachability, realtime state, and active scheduler policies.
- Use status badges/descriptions rather than plain paragraphs.
- Add dashboard notification preferences, light/dark/system themes, and authorized runtime scheduler policy controls through work package H. Do not add API keys/tokens or password reset in this scope.

### F8. Shared states

- Replace plain centered text with polished skeletons, icon-led empty states, retryable errors, safe not-found screens, and inline mutation feedback.
- Never fall back to illustrative operational data in protected routes.

---

## 11. Work package G — API/read-model support for truthful UI

Prefer extending read models over reconstructing business meaning in React.

Likely additions:

- `GET /api/dashboard/summary` for real quick stats and safe health summary.
- `GET /api/jobs/tag-suggestions` for owner-scoped tag keys/values.
- Wire existing `GET /api/clusters/{id}/jobs` in the frontend.
- Add an owner-aware worker detail projection only if needed for the current-job link.
- Add a safe system status projection only if the top-bar health control cannot be truthful from existing health/realtime contracts.

Rules:

- Job counts/search/tags/recent jobs are owner-scoped.
- Cluster/worker topology remains shared but must not expose another user's job identity.
- Cap list sizes and validate query bounds.
- Keep controllers thin and SQL in existing repository/query boundaries.
- No schema change is expected for work package G; use existing timestamps, capacity snapshot, tags, workers, submissions, attempts, and events. Work package H will require additive migrations for its new durable operational features.

---

## 12. Work package H — operational controls and advanced product features

**Priority:** P2 after the core runtime and referenced screens are correct

**Goal:** implement the useful controls suggested by the reference designs and clarified product scope as real, authorized, observable features. None of these controls may be a visual-only placeholder.

### H1. Authenticated administration and operation tracking

Cluster drain, worker restart, runtime policy mutation, and global metrics are available to every authenticated company user. They remain distinct from owner-scoped job data.

- Use authentication as the sole capability boundary; there are no privileged roles or promotion/bootstrap steps.
- Existing and newly registered/password/OAuth users receive the same complete administrative control surface.
- Keep owner-resource `404` semantics unchanged even though infrastructure controls are shared.
- Add durable operation/audit records containing operation ID, type, target, requester, requested/started/finished timestamps, state, and a bounded safe result/error. Do not store raw credentials, commands, environment values, or stack traces.
- UI infrastructure controls are visible to every signed-in user; unauthenticated requests remain rejected by Spring Security.

### H2. Cluster drain and resume

Add real contracts such as:

```text
POST /api/clusters/{clusterId}/drain
POST /api/clusters/{clusterId}/resume
GET  /api/administration/operations/{operationId}
```

Semantics:

- Drain changes the durable cluster state to `DRAINING` transactionally and immediately removes it from global scheduling eligibility.
- Graceful drain allows active attempts to finish while rejecting new placement.
- Display active-attempt count and progress; never claim completion while work is still active.
- If forced drain is later offered, it must be a separate explicit confirmation that follows canonical cancellation/fencing behavior rather than killing containers behind the lifecycle system.
- Resume returns a cluster to eligibility only after fresh capacity/worker health proves it is usable.
- Repeated drain/resume requests are idempotent and auditable.
- The reference **Drain Cluster** button becomes enabled only after these behaviors pass live tests.

### H3. Worker restart with portable supervision

Add contracts such as:

```text
POST /api/workers/{workerId}/restart
```

A true restart must work in both supported modes:

- Compose workers may rely on the service restart policy after a deliberate, authenticated restart command.
- Native Windows workers launched by `pulsegrid.ps1` need a small managed supervisor loop. The worker should exit with a dedicated restart code; the wrapper relaunches only for that code and still terminates when `pulsegrid.ps1 stop` kills the managed tree.
- A worker with an active attempt must first drain or reject the restart unless the user explicitly chooses the canonical cancellation path.
- Restart changes worker session ID, resets heartbeat sequence safely, becomes stale during the transition, then returns fresh. It must not create a duplicate execution or leak capacity.
- Never implement “restart” as deleting an in-memory registry entry or refreshing a heartbeat.

### H4. Durable dashboard notifications and preferences

Add additive notification/preferences tables and owner-scoped APIs:

```text
GET  /api/notifications?status=unread&page=&size=
POST /api/notifications/{id}/read
POST /api/notifications/read-all
GET  /api/notification-preferences
PUT  /api/notification-preferences
```

- Generate notifications idempotently from safe owner-visible lifecycle/operational events.
- Initial categories: succeeded, failed/dead-lettered, retrying, cancelled/timed-out, and administrative-operation completion for the requester.
- Preferences control dashboard notifications only unless a real external delivery channel is separately implemented; do not imply email/push delivery.
- Bell badge is the real unread count, updates through WebSocket invalidation, and has an accessible list/read-state UI.
- No cross-owner notification, count, search, or realtime leakage.

### H5. Light, dark, and system themes

- Add `theme = light | dark | system` to persisted user settings through an additive migration and existing settings API.
- Convert shared tokens/components to semantic colors so every protected page and the public/auth surfaces remain readable in each theme.
- Apply the saved/system theme before React paint to avoid a bright/dark flash, while retaining a safe no-JavaScript default.
- Validate contrast, focus, charts, status colors, browser autofill, and reduced motion in all modes.
- Theme is a preference, not a second unrelated stylesheet per page.

### H6. Authorized bounded log download

Add a real streaming endpoint per owned attempt/stream, for example:

```text
GET /api/jobs/{jobId}/attempts/{attemptId}/logs/{stream}/download
```

- Preserve owner checks and safe path resolution beneath the artifact root.
- Stream rather than loading the file into memory.
- Enforce configured maximum bytes and a truthful truncation/error contract.
- Use sanitized `Content-Disposition` filenames and plain-text content type.
- Return stable unavailable/not-found behavior without exposing host paths.
- Add Download stdout/stderr controls only for available artifacts.

### H7. Runtime scheduler-policy mutation

Add authenticated administration contracts:

```text
GET /api/administration/scheduler-policies
PUT /api/administration/scheduler-policies
```

- Persist active job, cluster, and local policy IDs with a revision and audit record so restart behavior is deterministic.
- Validate against the existing policy registries before committing; an invalid combination changes nothing.
- Scheduler decisions read one consistent configuration revision per decision/tick.
- Existing jobs/attempts remain valid; changing policy affects future selection only and never rewrites durable history.
- Support optimistic concurrency so two settings pages cannot silently overwrite each other.
- Settings displays active descriptions and a confirmation explaining scope; every signed-in user can update them.

### H8. Bounded metrics time-series and metrics page

- Add deliberate collection/sampling contracts rather than deriving fake curves from one snapshot.
- Persist bounded cluster and worker CPU/memory/queue/running-attempt samples; add attempt execution samples only when the worker can publish real Docker measurements.
- Define sampling interval, UTC timestamps, retention cleanup, downsampling, maximum range, maximum points, and missing-sample semantics.
- Add range/resolution APIs with fixed metric allowlists and no user-controlled metric/SQL names.
- Add a Metrics page linked from Quick stats plus cluster/worker/job metric panels where data exists.
- Every chart includes accessible title, units, legend, textual summary/table, loading, empty/gap, stale, and error states.
- Do not reconstruct historical series from current counters, interpolate outages as real data, or label unsupported measurements as zero.

### H9. Reference controls and menus

With H1–H8 implemented, enable the currently unsupported reference affordances:

- top-bar notification bell/count;
- Quick stats **View metrics**;
- Cluster Detail **Drain Cluster** and a resume state;
- Worker **Restart** action;
- Settings notification, theme, and runtime-policy sections;
- Job Detail log downloads;
- Cluster Events tab backed by durable capacity/health/drain/restart operational events;
- ellipsis menus only when they contain real actions.

Checkboxes in Jobs/Clusters remain absent unless a concrete bulk action and backend contract are added. Selection with no operation is not useful functionality.

### H10. Acceptance gate

- Authentication-only administration is enforced by backend integration tests.
- Drain/resume and restart pass live lifecycle, idempotency, fencing, capacity-release, and Windows supervisor tests.
- Notification unread/read/preferences pass two-user isolation and realtime tests.
- All themes pass target-route Axe/contrast/visual tests.
- Log download passes ownership, traversal, size, missing-file, and streaming tests.
- Runtime policy changes persist across restart and affect only subsequent decisions.
- Metrics retention/range/downsampling and UI gaps are tested with real samples.
- No enabled control exists without a successful real operation behind it.

---

## 13. Work package I — tests, visual proof, and release gates

### I1. Backend

- Legacy/current heartbeat decoder fixtures.
- Message type/version/missing-field/malformed-body tests.
- Listener non-dispatch and safe error-handler tests.
- Heartbeat TTL/delivery configuration tests where feasible.
- OAuth concurrent first-login regression.
- Owner-scoped tag/dashboard/worker projection tests.
- Existing scheduler, lifecycle, fencing, capacity, outbox, auth, and worker suites remain green.

### I2. Frontend mocked tests

- Full jobs filters/sort/pagination/actions.
- Create wizard, `.env` parser, tag suggestions, validation, draft, clone, submit.
- Detail timeline/tabs/attempt selection/stdout/stderr/cancel.
- Cluster/worker filters, capacity, stale and privacy states.
- Settings save/cancel/diagnostics.
- Keyboard and focus behavior for dialogs, menus, tabs, stepper, combobox, file import.
- No serious/critical Axe violations.
- No horizontal overflow at all target widths.

### I3. Visual regression

Add stable mocked-data screenshots for:

- Jobs list at 1672×941.
- Job detail overview at 1672×941.
- Create Job Resources step at 1672×941.
- Clusters list at 1672×941.
- Cluster overview at 1672×941.
- Workers, Settings, and representative mobile states.

The supplied AI images guide hierarchy and visual language; do not perform brittle pixel comparison directly against text/data that do not match the real product. Accept new Playwright goldens only after a deliberate human/reference comparison.

### I4. Full verification commands

```powershell
cd D:\Projects\PulseGrid\backend
mvn test
mvn -DskipTests package

cd D:\Projects\PulseGrid\frontend
npm ci
npm run build
npm run test:e2e

cd D:\Projects\PulseGrid
docker compose config --quiet
.\pulsegrid.ps1 restart

cd D:\Projects\PulseGrid\frontend
npm run test:e2e:live
```

Then verify:

- no new `ERROR`, envelope-instantiation, listener-without-error-handler, or unbounded redelivery messages in operation/service logs;
- both clusters and all workers fresh;
- broker queues stable and DLQ contents explainable;
- happy-path job succeeds with marker log;
- deliberate failure reaches its canonical terminal state;
- no execution containers or active allocations remain after terminal jobs;
- `pulsegrid.ps1 stop` leaves no managed processes.

---

## 14. Delivery sequence and gates

### Phase 0 — freeze evidence

- Preserve failing log excerpts, legacy JSON fixture, failed attempt stderr, queue counts, and reference hashes in test fixtures/this document without copying secrets.

**Gate:** every reported root cause is reproducible by a focused test or immutable runtime artifact.

### Phase 1 — runtime release blockers

- Work packages A and B.

**Gate:** complete Maven reactor passes and upgraded broker volume starts without NPE/backlog growth.

### Phase 2 — creation contract and successful workflow

- Work packages C and D before broad visual work.

**Gate:** live known-good job reaches `SUCCEEDED` and failure path is leak-free.

### Phase 3 — design system and shell

- Work package E, including landing contrast.

**Gate:** shared components/tokens exist, shell is responsive/truthful, mocked suite is green.

### Phase 4 — operational pages

- Work packages F and G in this order: Jobs, Job Detail, Create integration polish, Clusters, Cluster Detail, Workers, History, Settings.

**Gate per page:** real API, reference comparison, loading/empty/error, keyboard, mobile, Axe, screenshot.

### Phase 5 — operational controls and advanced features

- Work package H in dependency order: authenticated administration/operations, drain/resume, portable worker restart, notifications/preferences, themes, log download, runtime policies, metrics time-series, then reference-control enablement.

**Gate per feature:** authorized backend behavior, durable/auditable state where required, failure/recovery behavior, accessible UI state, and a live test. A button rendering successfully is not a gate.

### Phase 6 — final proof

- Work package I and coordinated backend restart.

**Gate:** all commands and both live flows pass twice from a stopped stack.

---

## 15. Definition of done

- [x] Retained legacy Solace data no longer throws `EventEnvelope` NPEs.
- [x] Current envelope metadata remains strict for every durable message.
- [x] Heartbeats expire/drain and do not create an unbounded persistent backlog.
- [x] JMS listener failures have structured safe logs and bounded redelivery behavior.
- [x] OAuth concurrent first login creates exactly one user/provider link.
- [x] Complete backend reactor passes, including worker tests.
- [x] Frontend build and all mocked Playwright desktop/mobile projects pass.
- [x] Public landing has no serious/critical Axe violations.
- [x] Real `alpine:3.20`/`echo marker` job reaches `SUCCEEDED` with persisted stdout.
- [x] Deliberate nonzero exit retries/terminates correctly with no leak.
- [x] Create Job is a real four-step wizard.
- [x] Container image and shell-command semantics are clear.
- [x] `.env` import is client-side, editable, validated, and secret-aware.
- [x] Tags use suggestions/chips while retaining safe custom values.
- [x] Jobs, job detail, clusters, and cluster detail visually follow the supplied references.
- [x] Workers, History, and Settings use the same design system and real data.
- [x] Cluster drain/resume is authorized, durable, idempotent, observable, and safe with active work.
- [x] Worker restart is a true supervised restart on native Windows and Compose, with no duplicate execution or capacity leak.
- [x] Notification count/read state/preferences are durable, owner-scoped, and realtime.
- [x] Light/dark/system themes persist and pass contrast/accessibility checks.
- [x] Available stdout/stderr logs can be downloaded through an owned, traversal-safe, bounded streaming endpoint.
- [x] Every authenticated user can mutate scheduler policies with validation, revisioning, audit, persistence, and future-decision-only semantics.
- [x] Metrics time-series use real bounded samples, retention/downsampling, truthful gaps, and accessible charts.
- [x] No enabled visual-only buttons, badges, charts, telemetry, data, or destructive controls exist.
- [x] Owner isolation remains proven across jobs, logs, search, activity, realtime, tags, recent jobs, and worker workload identity.
- [x] Key desktop/mobile routes pass keyboard, focus, overflow, contrast, Axe, and visual-regression checks.
- [x] `pulsegrid.ps1` can restart the rebuilt stack transactionally and stop it cleanly.

---

## 16. Instruction to the implementation Codex session

Start with work package A. Do not begin the visual rebuild until the full backend reactor is green and a live known-good job has succeeded. At every phase, report the exact test evidence and any unavailable external/manual step. Do not claim completion based only on compilation, mocked UI tests, healthy worker heartbeats, or a job reaching `SCHEDULED`; the acceptance boundary is a successful real container lifecycle with persisted logs plus the complete UI/test gates above.
