# PulseGrid implementation progress

## Current work package

- Phase 5 / Work Package H: finish advanced-feature persistence, authenticated administration, accessibility, and retained-volume live verification.

## Files intentionally changed

- `backend/common/pom.xml`, `backend/pom.xml` — shared decoder dependencies and reactor-safe focused-test configuration.
- `backend/common/.../messaging/{MessageDecodeFailure,MessageDecodingException,StrictMessageDecoder,SafeJmsListenerErrorHandler}.java` — explicit safe decoding/error boundary.
- Control-plane and worker JMS consumers/configuration plus focused tests — strict dispatch and safe error handlers.
- Listener sessions are transacted so handler/decode failures reach broker redelivery; durable outbox/lifecycle publications are explicitly DMQ-eligible.
- `HeartbeatPublisher`, worker JMS configuration/application settings, and tests — non-persistent 10-second heartbeat QoS.
- `infra/solace/bootstrap.sh` — existing metrics queue is idempotently updated to respect TTL.
- Historical/current heartbeat fixtures under control-plane test resources.
- `OAuthAccountService`, `AuthUserRepository`, and `ReleaseBoundaryPostgresIntegrationTest` — normalized-email insert convergence with five repeated concurrency trials.
- `docs/PULSEGRID_IMPLEMENTATION_PROGRESS.md` — durable phase ledger (this file).
- Pre-existing workspace changes preserved: `pulsegrid.ps1`, the active July 16 plan/handover files, and `images/`.
- `V6__operator_dashboard_features.sql` plus corrective `V7__remove_operator_role.sql`; notification, metric, scheduler-policy, theme, log-download, and worker-restart backend boundaries; corresponding frontend APIs/pages/controls; native supervisor and Solace restart subscription updates.

## Frozen decisions and contracts

- PostgreSQL remains authoritative; Solace delivery is at least once.
- Current envelopes require event ID, type, version, correlation ID, occurred-at timestamp, and payload.
- No IDs are synthesized for commands or lifecycle events.
- Only the proven pre-`a17e298` bare worker-heartbeat shape may be acknowledged/discarded, and only on `q.pulsegrid.metrics`.
- Decode/error logs must contain safe metadata only, never message bodies, commands, environment values, credentials, or tokens.
- Heartbeats are replaceable snapshots; commands and lifecycle events remain persistent.
- PulseGrid is an internal trusted-user tool: authentication is the only capability boundary. Every signed-in user sees and can invoke all infrastructure controls; owner-scoped job privacy remains unchanged.

## Tests and evidence

- Authority files read completely in required order on 2026-07-16.
- Audited baseline retained from the active plan: backend 140 tests with 1 failure and 1 skipped before worker; focused common/worker tests passed (9/17); frontend mocked suite 26 passed and 2 serious contrast failures; Compose config passed.
- Historical pre-`a17e298` record/publisher shape captured as `legacy-worker-heartbeat-pre-a17e298.json`; current envelope fixture captured separately.
- Messaging focused gate: 24 passed, 0 failed, 0 skipped (13 control-plane, 11 worker) on Java 21.
- `ReleaseBoundaryPostgresIntegrationTest`: 6 passed, 0 failed, 0 skipped; concurrency scenario executed five times in one PostgreSQL/Testcontainers gate.
- First attempted Maven clean could not delete the running packaged control-plane JAR; no process was killed. Normal incremental compile/test then rebuilt changed classes successfully.

## Live verification

- No application-level success/failure live test jobs created in this implementation session yet. One sanitized malformed-command broker probe was deliberately sent and is retained in the DLQ as release evidence.
- Known audited failed job ID: `b5b44f7d-9ea5-426f-8bc3-f1e47d8f4490` (historical evidence only; shell syntax failure, not scheduler failure).

## Unresolved findings / blockers

- Full Maven reactor passed: common 9, control-plane 151, worker-agent 21; total 181 passed, 0 failed/errors, 1 conditional skip (`JdbcJobRuntimeReaderTest`).
- Retained-volume restart `pulsegrid-restart-20260716-134021.log` passed; no envelope NPE/error-handler warning, all five workers healthy at 0–2 seconds heartbeat age, metrics queue `respectTtlEnabled=true`, and live depth stayed low (2 then 3). `spooledMsgCount` was confirmed to be a cumulative counter, not current depth.
- Follow-up transacted-listener/DMQ gate: 25 focused tests passed, then the complete 181-test reactor passed again with the same one conditional skip.
- First live transacted-listener attempt exposed Solace direct-transport incompatibility before any command dispatch: all worker listener binds were rejected, and the sanitized malformed command remained queued at depth 1 with no executor/container activity. The connection factories now force guaranteed (non-direct) transport; 27 focused tests pass.
- Final poison-message proof after guaranteed-transport restart: worker queue depth 0, exactly 5 broker redeliveries, 1 transfer to `q.pulsegrid.dlq`, six metadata-only `MISSING_ENVELOPE_FIELDS[eventId]` warnings, and no execution container. Final reactor: common 9, control-plane 152, worker 22; 183 total tests, 0 failures/errors, 1 conditional skip.
- Phase 1 is green. The single probe message intentionally remains in the shared DLQ as explainable release evidence.
- Phase 2 Create Job wizard, env parser/editor, structured tag editor, owner-scoped suggestion API, review/redaction behavior, responsive styling, and initial mocked/live test adaptation are implemented. Browser verification confirmed one panel at a time and no horizontal overflow on Basics and Resources.
- Create Job focused frontend gate is green on desktop and mobile (wizard, clone redaction, parser). The new ARIA tag-list issue is fixed, the pre-existing landing preview contrast blocker is fixed, and protected-route Axe checks are green on both viewports.
- Owner-scoped tag suggestions now have PostgreSQL integration coverage: 7 release-boundary tests pass, including five concurrent OAuth repetitions and distinct/filter/owner-isolation assertions.
- The canonical live suite asserts the 202 response/durable ID, ordered events, placement, stdout, outbox publication, capacity release, container removal, persistence after refresh, retry/backoff to `DEAD_LETTER` for `exit 7`, safe exit metadata, and second-user API/search/activity/realtime isolation.
- The rebuilt retained-volume live suite passes in 43.2 seconds. Success reached `SUCCEEDED`; `exit 7` retried once and reached `DEAD_LETTER`; all placement/event/outbox/allocation/container/isolation assertions passed.
- Live proof uncovered and fixed two real lifecycle-history defects: immediate submission now persists `job.queued` in `job_events` in the same transaction as its outbox row, and failure follow-up events use a PostgreSQL-representable one-microsecond causal offset so `attempt.failed` deterministically precedes `job.retrying`/`job.dead_lettered`.
- Startup/repeatability evidence: clean stop/status proved all seven managed processes and both Compose services stopped; a no-`SkipBuild` start and subsequent coordinated rebuild restarts all completed with retained volumes. Latest green restart log: `.pulsegrid/logs/pulsegrid-restart-20260716-144701.log`.
- Phase 3 design foundation is implemented: semantic token/component layers, reusable UI/data primitives, polished shared states, responsive shell quick statistics, explicit realtime state, and deterministic landing-page contrast. Desktop/mobile landing contrast now passes 2/2 consistently.
- `GET /api/dashboard/summary` returns owner-scoped job counts plus real shared topology/freshness counts; PostgreSQL release-boundary coverage passes 8 tests (including five OAuth concurrency repetitions). Tag suggestions and cluster recent jobs complete Work Package G's intended read-model additions without schema changes.
- Phase 4 pages have been rebuilt around real contracts: complete Jobs/History URL filters and paging, rich Job Detail timeline/attempt/log/event views, filterable capacity-aware Clusters/Workers, owner-visible cluster jobs, worker heartbeat/session detail, and diagnostic Settings cards.
- No authority blocker identified.
- Work Package H implementation compiles and the frontend production build passes (1,677 modules). Focused authenticated-administration authorization passes 2/2; focused desktop/mobile owner-cache and protected-route accessibility passes 4/4.
- Worker restart completion now requires a fresh healthy heartbeat from a different persisted worker session, avoiding false success from a final pre-exit heartbeat. Busy restart rejection and failed resume remain durable audited operations instead of rolling back.
- Phase 5/6 backend gate is green: common 9, control-plane 160, worker 23 = 192 tests passed, 0 failures/errors, 1 platform-conditional symlink skip. PostgreSQL release-boundary coverage includes notification owner isolation/idempotency, policy optimistic concurrency/audit, and worker-restart new-session completion.
- Explicit `npm ci` completed from a clean stopped stack: 84 packages installed, 0 vulnerabilities. Production build remains green at 1,677 modules. The complete mocked desktop/mobile/Axe/visual suite passes 40/40, including dark Metrics, themes, drain, and restart controls.
- V6 applied successfully to the retained PostgreSQL volume. V7 removes its role column and renames its operation/preference persistence to administrative terminology; persisted theme, worker session tracking, durable administrative operations/notifications/preferences, scheduler-policy config, and retained metric samples remain. All five worker rows have fresh persisted session IDs.
- Retained Solace provisioning added all five restart subscriptions on the first V6 restart and proved them idempotent on subsequent starts; existing subscriptions and volumes were preserved.
- Complete live pass 1 (2/2, 1.2m): success job `815b0971-2bff-435d-833d-8a6acff45739`, exit-7/dead-letter job `08abd694-d7b1-45e2-8d41-aaf3a04283db`, worker restart operation `1ead2da0-4e4f-4fe2-a7f7-c6631f7655c7`.
- Clean stop/status/start then complete live pass 2 (2/2, 1.2m): success job `daf7de34-e981-4ee8-82c6-e04613723486`, exit-7/dead-letter job `499fe1ba-f2c8-4eda-8237-05a571fbf71d`, worker restart operation `6144811c-453d-47f5-bc03-0956abddcc2f`. Policy revision 4 was read back after restart before mutation, proving persistence.
- Both live passes prove ordered durable events, published outbox, exact retry/dead-letter behavior, released allocations/containers, bounded tail/download ownership, two-user isolation, drain/resume, true supervised worker relaunch/new session, durable operation audit, notifications, theme persistence, policy mutation, and real retained metrics.
- In-app browser verification against the running dark dashboard confirms rendered real Jobs state, no horizontal overflow, and corrected single-column quick-stat layout. CSS-only final adjustment uses the shared shell primitive.
- Post-adjustment production build passes and the complete mocked/Axe/visual suite passes again at 40/40. Final runtime health: all seven managed processes running, PostgreSQL healthy, Solace running, 5/5 workers fresh/healthy with sessions, 0 active allocations, 0 active attempts, no execution containers, 432 real metric samples in the preceding two minutes, and no current managed stderr error matches.
- Stable visual regression now has 18 Windows Chromium baselines: Jobs, Job Detail, Create Job, Clusters, Cluster Detail, Workers, and Settings at 1672×941 plus mobile, with Worker Detail and dark Metrics on both projects. Clean replay passed 12/12 and the unified final suite passed 40/40.
- Authentication-only administration correction is complete. `V7__remove_operator_role.sql` drops `users.operator`, renames durable operation/preferences storage, and `V8__rename_administration_notification_category.sql` safely migrates notification data and its constraint. The retained database is at V8 with no role column or old operations table.
- The auth principal and `/api/auth/me` contract no longer contain a capability flag; `ROLE_OPERATOR`, promotion documentation, and frontend role gating are removed. Administrative operations, scheduler policies, and metrics use `/api/administration/**` while cluster and worker action routes remain authenticated shared controls.
- Final correction gates: focused authentication boundary 2/2, fresh-schema PostgreSQL migration/release boundary 11/11, production build 1,677 modules, complete Maven reactor 192 passed with 1 platform-conditional skip, complete desktop/mobile/Axe/visual suite 40/40, focused retained-stack live proof 1/1, and successful seven-process coordinated restart. Browser verification with a previously ordinary account confirms Metrics navigation/page and mutable runtime policies without promotion.

## Exact next action

- Implementation and release proof complete; hand off without committing or pushing.
