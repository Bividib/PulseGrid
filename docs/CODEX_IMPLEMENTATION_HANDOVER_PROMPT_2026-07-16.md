# Codex implementation handover prompt

Copy this entire prompt into the new Codex session. The new session must have `D:\Projects\PulseGrid` as its workspace.

---

You are the single primary implementation agent responsible for taking PulseGrid from its current audited state to the completed state defined in the repository plan.

Workspace:

```text
D:\Projects\PulseGrid
```

Your job is to implement, test, and verify the complete plan—not to produce another plan, summarize the repository, or stop after a partial prototype. Work autonomously and sequentially until the requested scope is genuinely complete or until a blocker requires new user authority. Do not spawn subagents or split this work among parallel agents unless the user explicitly changes this instruction. The runtime, API, security, persistence, frontend, and live-test changes are deliberately being kept under one architectural owner to prevent contract drift.

## Authority and reading order

Before editing anything, read these files completely in this order:

1. `D:\Projects\PulseGrid\.agents\AGENTS.md`
2. `D:\Projects\PulseGrid\IMPLEMENTATION.md`
3. `D:\Projects\PulseGrid\docs\PULSEGRID_RUNTIME_WORKFLOW_AND_UI_REBUILD_PLAN_2026-07-16.md`
4. `D:\Projects\PulseGrid\pulsegrid.ps1`
5. Only the source files and tests directly relevant to the current work package.

The July 16 runtime/UI rebuild plan is the active execution plan. `IMPLEMENTATION.md` remains the product and architecture authority where the active plan does not deliberately refine it. Older documents whose names contain “completion,” “final,” “audit,” or “handoff” are historical context only; they are not evidence that the current repository is finished and must not override the active plan. IMPLEMENTATION.md is sightly old.

Inspect all five unique reference designs in `D:\Projects\PulseGrid\images` at original resolution before frontend implementation. There are eight filenames but three byte-identical duplicate pairs:

```text
(1).png == (1.png   Jobs
(2).png == (2.png   Job detail
(3).png == (3.png   Create Job
(4).png              Clusters
(5).png              Cluster detail
```

Use the five unique images as the visual source of truth for the authenticated product. The existing landing, sign-in, registration, and OAuth surfaces are working and should not be redesigned; only targeted shared-token and accessibility corrections are allowed there.

## Required outcome

PulseGrid is not complete until all of these are true:

- An upgraded machine with retained PostgreSQL and Solace volumes starts without event-envelope instantiation failures.
- A real authenticated `POST /api/jobs` sends a trusted workload through PostgreSQL, outbox, Solace, scheduler, regional placement, worker, Docker, lifecycle persistence, and bounded logs, ending in `SUCCEEDED`.
- A deliberate nonzero-exit job retries and reaches the canonical terminal state without a resource, process, message, or container leak.
- The complete Maven reactor, frontend build, mocked Playwright suite, accessibility suite, visual checks, startup checks, and live full-stack tests pass.
- The authenticated frontend matches the density, hierarchy, polish, and functionality of the supplied references while using real project data and project regions (`eu`, `am`).
- Cluster drain/resume, true worker restart, dashboard notifications/preferences, light/dark/system themes, bounded log download, authorized runtime scheduler-policy mutation, and real bounded metrics time-series work end to end.
- API tokens are not implemented.
- No enabled UI control exists without real, authorized, tested behavior behind it.

## Known audited state—do not rediscover this from scratch

Use these facts as the initial hypothesis, then verify only what is necessary for the active work package:

1. The control-plane log showed `ValueInstantiationException` / `NullPointerException: eventId` in `WorkerHeartbeatConsumer`.
2. Git history proves that before commit `a17e298`, workers published a bare legacy `WorkerHeartbeatEvent`; current code expects `EventEnvelope<WorkerHeartbeatEvent>`.
3. The retained Solace volume contained old heartbeat JSON. At audit time, `q.pulsegrid.metrics` had roughly 4,000 accumulated heartbeat messages while the shared broker DLQ was empty.
4. Current envelope invariants are correct for durable messages. Do not weaken them or synthesize IDs for commands/lifecycle messages merely to deserialize old data.
5. The failed manual job was not a scheduler failure. It routed and executed twice, then dead-lettered because the user submitted image `python:3.12` and command `print("hello world")`. The worker executes a shell command, and stderr was `sh: 1: Syntax error: word unexpected (expecting ")")`. A valid Python command is `python -c "print('hello world')"`; the canonical smoke job is `alpine:3.20` with `echo <unique-marker>`.
6. At audit time, PostgreSQL, Solace, both clusters, and all five workers were healthy and fresh. Treat current runtime state as mutable; recheck it before a restart or live test.
7. `frontend/npm run build` passed.
8. `frontend/npm run test:e2e` had 26 passing and 2 failing tests. Both failures were serious WCAG color-contrast problems in the landing-page miniature dashboard preview on desktop/mobile.
9. `backend/mvn test` ran 140 tests, failed one PostgreSQL concurrency test, skipped one test, and stopped before the worker module. The failure was `ReleaseBoundaryPostgresIntegrationTest.concurrentFirstOAuthLoginCreatesOneUserAndOneProviderLink`, caused by a race between the ordinary `users_email_key` and the normalized `lower(email)` conflict path.
10. `backend/mvn -pl worker-agent -am test` passed all common and worker tests.
11. `docker compose config --quiet` passed.
12. `pulsegrid.ps1` was recently hardened for PATH portability, operation transcripts, dependency synchronization, startup verification, and rollback. Preserve that work and improve it only when the active plan requires portable worker supervision or further verified correctness.

## Working protocol

### 1. Preserve the workspace

- Expect a dirty working tree. Existing modifications belong to the user/current session.
- Never use `git reset --hard`, `git checkout --`, mass restoration, destructive cleanup, or volume/database resets.
- Do not edit or delete unrelated work.
- Do not commit, push, open a PR, rotate credentials, or change OAuth provider-console settings without explicit user authorization.
- Never print `.env` values, OAuth secrets, session cookies, tokens, database credentials, raw message payloads containing user data, or private artifact contents unrelated to a targeted test.

### 2. Maintain a durable progress ledger

At the start, create:

```text
D:\Projects\PulseGrid\docs\PULSEGRID_IMPLEMENTATION_PROGRESS.md
```

Keep it concise but current. It must contain:

- current work package and objective;
- files intentionally changed;
- decisions/contracts frozen;
- tests run with exact pass/fail counts;
- live verification evidence and created test job IDs;
- unresolved findings/blockers;
- the exact next action.

Update it at every phase gate and before any action likely to trigger context compaction. If your context is summarized or you resume later, reread the active plan and the progress ledger, then continue from the exact next action. Do not restart the audit or redo completed work.

### 3. Communicate while working

- Start with a concise outcome-oriented update naming the active work package.
- Send a short update at least every 60 seconds during long commands or live verification.
- State when frontend hot reload is sufficient and when a backend rebuild/restart is required.
- Do not stop merely to ask a preference when the active plan already fixes the decision.
- Ask only if new authority is required, destructive state would be affected, credentials/manual provider action is needed, or two materially different product choices are not resolved by the plan.

### 4. Implement in small, gated slices

- Use `apply_patch` for manual file edits.
- Prefer focused classes/components/tests over large speculative frameworks.
- Add a regression test for every runtime, security, ownership, concurrency, message, lifecycle, capacity, filesystem, or Docker bug fixed.
- Run the narrowest relevant tests first, then the package/phase gate.
- Do not move to the next phase while the current gate is red unless the failing test is proven unrelated and recorded with evidence. Existing known failures are not waivers; they are work to fix.
- Do not claim a feature complete because it compiles, renders, or reaches `SCHEDULED`.

## Mandatory execution order

Follow work packages A through I in `PULSEGRID_RUNTIME_WORKFLOW_AND_UI_REBUILD_PLAN_2026-07-16.md`. The following sequencing is non-negotiable.

### Phase 0: Preserve reproducible evidence

Before changing runtime code:

- Capture a sanitized legacy bare-heartbeat JSON fixture using the historical Java record shape, not secrets or an arbitrary synthetic schema.
- Preserve focused evidence of the envelope stack trace, failed job stderr, queue behavior, and known test failures in tests/fixtures or the progress ledger.
- Do not dump entire logs or broker messages into source control.

Gate: every root cause you intend to fix has a focused failing test or immutable sanitized fixture.

### Phase 1: Messaging upgrade safety and baseline correctness

Implement work packages A and B.

Messaging requirements:

- Add an explicit top-level JSON/message decoding boundary before constructing strict Java records.
- Separate malformed JSON, missing envelope fields, unsupported type/version, invalid typed payload, retryable handler failures, and known legacy heartbeat snapshots.
- Strict current envelopes must still require event ID, event type, version, correlation ID, occurred-at timestamp, and payload.
- Never invent IDs for durable commands or lifecycle messages.
- Detect only the proven legacy bare-heartbeat shape on `q.pulsegrid.metrics`, record a bounded safe warning/metric, acknowledge/discard it, and do not call the registry.
- Do not extend that discard behavior to job, placement, worker-command, cancellation, or lifecycle queues.
- Install safe listener error handlers in both JMS configurations. Logs may include destination, broker IDs/correlation IDs, declared type/version, delivery count, message length/hash, and missing field names; they must not include full user payloads, environment values, commands, tokens, or credentials.
- Preserve bounded redelivery/DLQ behavior for malformed current durable messages.
- Make heartbeats short-lived/non-persistent as appropriate for replaceable snapshots and configure `q.pulsegrid.metrics` to honor expiry. Keep commands and lifecycle events persistent.
- Make Solace bootstrap idempotently update existing queues.

OAuth concurrency requirements:

- Normalize email once.
- Make simultaneous verified first OAuth logins converge to exactly one user and one provider link regardless of which unique constraint PostgreSQL observes first.
- Prefer an explicit `INSERT ... ON CONFLICT DO NOTHING` plus normalized lookup or an equally transparent transactional algorithm. Do not catch and suppress arbitrary duplicate-key exceptions.
- Preserve provider-subject precedence and verified-email linking rules.
- Run the concurrency integration test repeatedly.

Phase 1 gate:

```powershell
cd D:\Projects\PulseGrid\backend
mvn -Dtest=ReleaseBoundaryPostgresIntegrationTest test
mvn test
```

The complete reactor, including worker tests, must pass. Restart against the existing Solace volume and verify no envelope NPE, fresh workers within two heartbeat intervals, and a stable low metrics-queue depth. Do not reset the broker volume to pass.

### Phase 2: Create Job contract and real main workflow

Implement work packages C and D before the broad UI redesign.

Create Job requirements:

- Replace the one-page fieldset form with a four-step wizard: Basics, Resources, Execution, Review.
- Clearly label the OCI reference as **Container image**, not a generic “image URL.” Show visible examples such as `alpine:3.20`, `python:3.12-slim`, and registry-qualified references.
- Clearly label the command as **Shell command** and explain that it runs through the container shell. Provide known-good examples but do not rewrite user commands silently.
- Add client-side `.env` file import with LF/CRLF, comments, blank lines, quoting, duplicate detection, size/row limits, editable rows, secret-aware review masking, and an advanced paste option. Never upload the raw file merely to parse it.
- Replace the raw tags textarea with an accessible chip combobox, common keys, owner-scoped historical suggestions, safe custom key/value support, and duplicate rejection.
- Preserve drafts, clone redaction, defaults precedence, region constraints, schedule/deadline validation, field-level backend errors, keyboard behavior, and accessibility.

Live workflow requirements:

- Extend the existing `frontend/tests-live/full-stack.spec.ts`; do not create a weaker duplicate harness.
- Submit `alpine:3.20` with `echo pulsegrid-live-ok-<uniqueRunId>`.
- Prove `202`, durable job ID, `SUCCEEDED`, exactly one successful attempt, real cluster/worker placement, ordered queued/routed/assigned/started/completed events, published outbox rows, marker in stdout, released capacity, no remaining execution container, persistence across refresh/REST reread, and second-user isolation.
- Add `alpine:3.20` with `exit 7` and a small retry count. Prove retry/backoff, canonical terminal state, safe reason/exit code, capacity release, and no container leak.

Backend JARs do not hot reload. Once Phase 1/2 backend code is packaged, perform one coordinated transactional restart with `pulsegrid.ps1`; do not kill individual components casually. Frontend changes may use existing Vite hot reload.

Phase 2 gate: both live flows pass against a normally started stack without deleting persisted data or broker volumes.

### Phase 3: Design system and authenticated shell

Implement work package E.

- Establish semantic design tokens and reusable UI/data components before rebuilding every page.
- Match the references: navy typography, restrained green accent, off-white canvas, white bordered panels, subtle shadow, compact radii, dense readable tables, status chips, progress bars, clear hierarchy, consistent spacing.
- Preserve responsive behavior at 1672×941, 1440×1000, tablet, and mobile. Reflow; do not simply shrink desktop UI.
- Preserve reduced motion and visible focus.
- Fix the existing landing miniature-dashboard contrast failures without redesigning the landing/auth product.
- Keep the sidebar, global search, activity, identity, and sign-out behavior, but align them visually.
- Add quick stats/system health only from real bounded APIs. WebSocket state must come from the existing real socket lifecycle.
- Do not show an unread notification count until its durable contract is complete in Phase 5.

Phase 3 gate: mocked Playwright desktop/mobile suites are green, no serious/critical Axe findings, and shared primitives—not page-specific hacks—drive the visual system.

### Phase 4: Reconstruct all operational pages

Implement work packages F and G in this order:

1. Jobs list
2. Job detail
3. Create Job integration polish
4. Clusters list
5. Cluster detail
6. Workers list/detail
7. History
8. Settings

For each page, do not advance until it has:

- a real API contract and truthful data;
- loading/skeleton, empty, stale where relevant, error, and not-found behavior;
- keyboard/focus behavior;
- desktop/tablet/mobile layout;
- Axe/contrast verification;
- a deliberate screenshot/reference comparison.

Important requirements:

- Jobs wires all existing server filters: query, multiple status, region, priority, created range, stable sort, page, and size. Include meaningful duration/placement/actions.
- Job Detail provides a truthful lifecycle timeline, summary, attempts, placement links, logs, persisted metrics, and safe events. Attempt selection must be explicit; do not assume `.at(-1)` is the latest unless the API contract guarantees ordering.
- Logs support stdout/stderr and bounded refresh/copy. Download comes in Phase 5.
- Clusters uses capacity/health tables and progress visualization, including stale and zero/missing-total behavior.
- Cluster Detail wires existing workers and cluster-jobs endpoints, with capacity, worker-health summary, recent owner-visible jobs, and worker table.
- Workers extrapolates the same design language. Another user's active job identity must never leak; show only `Busy` unless the job belongs to the signed-in user.
- History reuses terminal job filtering and real deep links.
- Settings contains real profile, job defaults, and diagnostics. Advanced preferences/policies/themes appear only when their Phase 5 contracts exist.
- Add only bounded, owner-safe read-model endpoints such as dashboard summary and tag suggestions. Keep controllers thin and persistence in repositories/query boundaries.
- Never show protected illustrative/demo records after API failure.

### Phase 5: Implement the desired advanced product features

Implement work package H. These features are wanted; they are not optional deferrals. They must be implemented end to end before their controls are enabled.

Use this dependency order:

1. Operator authorization and durable operation tracking
2. Cluster drain/resume
3. Portable true worker restart
4. Durable dashboard notifications and preferences
5. Light/dark/system themes
6. Authorized bounded log download
7. Runtime scheduler-policy mutation
8. Bounded real metrics time-series and Metrics page
9. Enable the corresponding reference controls/menus

Key rules:

- Add an explicit operator capability/role through additive migrations and backend enforcement. Existing ordinary users do not become operators silently. No API tokens.
- Cluster drain immediately removes the cluster from new scheduling, permits graceful completion, exposes progress, is idempotent/audited, and resumes only after fresh health/capacity.
- Worker restart must be real in Compose and native Windows modes. For native `pulsegrid.ps1` workers, implement supervised relaunch using a dedicated restart exit code while preserving clean `stop`. Never fake restart by deleting registry state.
- Reject or drain active workers before restart unless an explicit canonical cancellation flow is chosen. Preserve fencing, session ID/sequence, capacity, and no-duplicate-execution guarantees.
- Notifications require durable owner-scoped rows, unread/read-all state, preferences, idempotent generation, realtime invalidation, and no cross-user leakage. Preferences cover dashboard delivery unless an external channel is actually implemented.
- Themes persist as light/dark/system and apply before React paint. Every surface and chart must pass contrast/focus checks.
- Log download is an owned, traversal-safe, bounded streaming endpoint with sanitized filenames and no host-path leakage.
- Runtime policies are operator-only, validated against current registries, revisioned/audited, optimistic-concurrency protected, restart-persistent, and affect future scheduling decisions only.
- Metrics charts use real timestamped samples with retention, range limits, downsampling, maximum points, missing-sample semantics, accessible summaries/tables, and truthful gaps. Never manufacture a curve from a current snapshot.
- The reference notification bell/count, View Metrics, Drain Cluster, worker Restart, Settings preferences/themes/policies, log downloads, and Cluster Events appear only after their contracts pass.
- Jobs/Clusters selection checkboxes remain absent unless a concrete bulk operation is implemented. Empty ellipsis menus are forbidden.

Phase 5 gate: each feature passes authorization, persistence/audit where applicable, idempotency, failure/recovery, privacy, accessibility, and live behavior—not just component tests.

### Phase 6: Complete release proof

Implement work package I and execute every final gate.

Required commands:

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

Add stable mocked visual regression for the five reference screens at 1672×941, Workers, Settings, advanced features, themes, and representative mobile states. Use the supplied AI references for deliberate hierarchy/style comparison; do not use a brittle direct pixel comparison against different text/data.

Run the complete final gate twice from a stopped stack. Verify operation/service logs, queue stability, worker freshness, known-good success job, deliberate failure job, no active allocations/execution containers after terminal outcomes, and clean `pulsegrid.ps1 stop` behavior.

## Browser and visual verification

The application is currently local and may already be running. Use the available in-app browser workflow for localhost inspection and verification. Read its skill instructions completely before controlling the browser. Inspect DOM/state with supported browser APIs, use screenshots when visual comparison matters, and verify the result after each meaningful navigation or hot reload. Do not substitute source inspection for actual rendering checks.

Do not search the web merely to restyle the product; the supplied references are the design authority. Browse only if current official technical documentation is genuinely needed for an unstable library/provider behavior, and then use primary sources.

## Security and correctness invariants

Never regress these:

- PostgreSQL is authoritative; Solace and WebSocket delivery can be delayed/duplicated.
- Unsafe browser mutations require CSRF.
- Job ownership derives only from the authenticated principal.
- Another user's job-shaped resource remains `404`, not an ownership-revealing `403`.
- Operator endpoints use explicit authorization and audit; ordinary job ownership semantics remain unchanged.
- Worker/job/container commands and environment values never appear in metrics labels or decode-error logs.
- Secrets are not exposed through clone, events, notifications, search, activity, realtime, logs, downloads, errors, or screenshots.
- Current messages remain strictly versioned and typed.
- At-least-once messages remain idempotent and fenced.
- Every terminal attempt releases capacity exactly once.
- Artifact paths are resolved beneath the configured root and are never returned to clients.
- Image allowlists are enforced at admission and execution.
- No feature may be “implemented” only by changing frontend state.

## Completion and handoff behavior

Do not stop after Phase 1, after a successful job, or after visual pages. Continue through the complete active scope while safe work remains. At each phase gate:

1. Update `docs/PULSEGRID_IMPLEMENTATION_PROGRESS.md`.
2. Report the outcome first, then the exact tests/evidence.
3. State any remaining failures honestly.
4. Continue to the next phase if the gate is green.

If a gate is red, diagnose and fix it before proceeding. If a true blocker requires the user, report:

- the exact blocker;
- evidence and attempts made;
- why safe progress cannot continue;
- the smallest user decision/action needed.

Do not mark the project complete until every checkbox in Section 15 of `PULSEGRID_RUNTIME_WORKFLOW_AND_UI_REBUILD_PLAN_2026-07-16.md` is satisfied with evidence. In the final response, summarize implemented outcomes, migrations/contracts, test counts, live successful and failing job evidence, any manual/operator setup required, and clickable links to the active plan and progress ledger. Do not claim success based on compilation, mocked tests, healthy heartbeats, or a job merely reaching `SCHEDULED`.

Begin now with Phase 0 and Work Package A. Do not write another implementation plan.
