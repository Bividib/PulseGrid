# PulseGrid Agent Guidance

PulseGrid is a local-first, event-driven distributed research job scheduler. Treat `IMPLEMENTATION.md` as the product and architecture source of truth, and read `docs/AGENT_COLLABORATION_HANDOFF.md` before continuing milestone work.

## Collaboration Rules

- Keep changes scoped to the requested milestone, ticket, or review finding.
- Do not replace a small direct solution with broad framework code unless there is a concrete current requirement.
- Prefer clear Spring services, records, and focused package-private helpers over speculative abstraction layers.
- Introduce interfaces only when there are multiple real implementations, a tested boundary, or a framework contract that needs one.
- Avoid creating data-holder classes for every package. Reuse existing domain records and value objects when their meaning matches.
- Do not create large numbers of new classes to satisfy one ticket. If a change needs many new types, explain the boundary and tradeoff first.
- Preserve user and other-agent work. Never revert unrelated changes unless the user explicitly asks.

## Java And Spring

- Use Java 21 idioms where they improve readability.
- Prefer constructor injection and concrete collaborators for ordinary application services.
- Keep controllers thin: validate request shape, call application services, and return API models.
- Keep persistence details behind repository or catalog classes that already exist in the relevant package.
- Keep transaction boundaries explicit and close to the state transition they protect.
- Avoid hidden global state and mutable static fields.
- Prefer meaningful method names and small cohesive methods over generic helper utilities.

## Architecture Boundaries

- `backend/common` contains shared contracts, commands, events, resource models, and scheduler-neutral types.
- `backend/control-plane` owns durable state, admission, scheduling, placement, regional management, outbox publishing, recovery, and API projection.
- `backend/worker-agent` owns worker process behavior, heartbeats, command handling, Docker execution, logs, and lifecycle publication.
- PostgreSQL is the durable source of truth. In-memory registries are projections or fast local views, not authoritative durable state.
- Solace messages must be treated as at-least-once unless a stronger guarantee is explicitly implemented and tested.

## Review Guidelines

When reviewing changes, prioritize serious correctness risks before style:

- Consult `docs/review-knowledge-bank.md` for previously encountered failure modes and the invariants established to prevent them.

- Incorrect distributed-state behavior.
- Lost, duplicated, or silently acknowledged messages.
- Missing idempotency, fencing, stale-message, retry, or dead-letter handling.
- Database transaction, locking, ordering, and consistency errors.
- Capacity accounting races or resource leaks.
- Missing validation at API, message, filesystem, or Docker boundaries.
- Security regressions, especially unsafe image/command handling, path traversal, secret leakage, and overbroad logs.
- Over-engineering that makes the system harder to reason about without solving a current requirement.
- Missing focused tests for the risk being introduced.

Flag complexity when a class has too many responsibilities, when package boundaries become unclear, or when a change adds abstractions whose only implementation is the one being added.

## Testing And Verification

Use the narrowest meaningful tests while covering the real failure mode:

- Unit-test pure policy, admission, registry, scheduler, and placement behavior.
- Use repository tests for SQL shape, locking, transactional updates, and idempotency.
- Use Spring context tests for wiring only when the wiring itself is the risk.
- Add regression tests for every distributed-state, idempotency, or capacity-accounting fix.

Before claiming a backend change is verified, run from `backend`:

```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-21'
$env:Path="$env:JAVA_HOME\bin;$env:Path"
mvn test
```

Also run from the repository root when relevant:

```powershell
git diff --check
docker compose config --quiet
```

Docker Desktop may not be running. If live integration verification cannot run, state that clearly.
