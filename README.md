# PulseGrid

PulseGrid is a local-first, event-driven distributed research job scheduler.

> **Trusted-workload boundary:** worker containers are launched through a process with Docker-socket access. Authentication and image allowlists reduce accidental exposure; they do not make arbitrary submitted containers safe. Keep the default stack loopback-only and run only images and commands you trust.

For milestone status, the active user ticket, and the senior/intern Codex
workflow, read [`docs/AGENT_COLLABORATION_HANDOFF.md`](docs/AGENT_COLLABORATION_HANDOFF.md).

The initial implementation follows the updated architecture handoff:

- Java 21, Spring Boot, and Maven for the backend.
- A Maven multi-module backend rooted at `backend/`, with shared common types, a modular control plane, and separate worker agents.
- PostgreSQL as the durable source of truth.
- Flyway for database migrations.
- Solace PubSub+ as the event broker and command bus.
- React, Vite, and TypeScript for the dashboard.
- Docker-based worker execution.

## Project Layout

```text
backend/common         Shared domain enums, event envelopes, topic names, and queue names
backend/control-plane  REST API, outbox publisher, global scheduler, regional managers, recovery, projection, realtime
backend/worker-agent   Worker process skeleton for heartbeats, commands, Docker execution, logs, and lifecycle events
backend/control-plane/src/main/resources/db/migration  Executable Flyway migrations
db/migrations          Documentation pointers for the migration history
frontend               React/Vite/TypeScript dashboard shell
examples/jobs          Example job payloads/scripts
docs                   Architecture support docs
```

## Local Development

The intended local stack is:

```text
postgres
solace
control-plane
worker-eu-a
worker-eu-b
worker-eu-c
worker-am-a
worker-am-b
frontend
```

Build the backend from the backend Maven root:

```powershell
cd backend
mvn clean install
```

Run the control plane from the backend root:

```powershell
mvn -pl control-plane -am spring-boot:run
```

Or run it directly from its module after `mvn clean install`:

```powershell
cd backend/control-plane
mvn spring-boot:run
```

Start infrastructure and all local services with Docker Compose from the repo root:

```powershell
docker compose up --build
```

Compose performs both infrastructure initialization stages automatically:

```text
postgres -> postgres-migrate (Flyway V1 through V4)
solace -> solace-init (SEMP VPN/users/queues/subscriptions)
```

The application containers wait for those one-shot services to complete successfully.

Start only the preconfigured infrastructure:

```powershell
docker compose up -d postgres postgres-migrate solace solace-init
```

Useful local endpoints:

```text
PostgreSQL:     localhost:5432
Solace Manager: http://localhost:8081
Solace SMF:     localhost:55555
Control plane:  http://localhost:8080
Frontend:       http://localhost:5173
```

Default local infrastructure credentials are listed in `.env.example`. Copy that file to `.env` and replace the defaults before using the stack outside local development.

Browser authentication uses Spring Security with BCrypt passwords and PostgreSQL-backed Spring Session JDBC. The Vite proxy keeps `/api` and `/ws` same-origin; unsafe requests first obtain `GET /api/auth/csrf` and send its named header. Registration is intended for local development and should be disabled before non-loopback exposure.

Set `PULSEGRID_EXECUTION_ALLOWED_IMAGE_PATTERNS` to comma-separated Java regular expressions to enforce the same image policy during admission and again on workers. An empty value permits all images for local trusted-workload experiments.

Verify initialization:

```powershell
docker compose ps
docker compose logs postgres-migrate
docker compose logs solace-init

docker compose exec postgres psql -U pulsegrid -d pulsegrid -c "\dt"
curl.exe -u admin:admin "http://localhost:8081/SEMP/v2/config/msgVpns/pulsegrid/queues?count=100"
```

For local testing, the root helper script starts Docker dependencies plus local backend, workers, and frontend processes:

```powershell
.\pulsegrid.ps1 start
.\pulsegrid.ps1 status
.\pulsegrid.ps1 logs
.\pulsegrid.ps1 stop
```

Useful variants:

```powershell
.\pulsegrid.ps1 start -SkipBuild
.\pulsegrid.ps1 start -NoWorkers
.\pulsegrid.ps1 start -KillConflicts
.\pulsegrid.ps1 logs -Follow
.\pulsegrid.ps1 restart
```

## Authentication and optional OAuth

Local registration and password login work without an external provider. OAuth is disabled in `.env.example`; enable a provider only after setting its client ID and secret. The exact callbacks are:

```text
Google: http://localhost:5173/login/oauth2/code/google
GitHub: http://localhost:5173/login/oauth2/code/github
```

The provider console, `PULSEGRID_OAUTH_REDIRECT_BASE_URL`, frontend origin, and allowed origin must agree. Keep client secrets only in the ignored `.env` file or a secret manager. A GitHub webhook and GitHub App private key are not used for login.

## Submit and observe a safe job

After signing in, use **Create job** and a trusted image such as `alpine:3.20`. A minimal command is `echo pulsegrid-ok`. The job detail screen is a PostgreSQL-backed snapshot; realtime events only trigger refreshes. Logs are bounded and are unavailable after their local artifact is removed.

## Scheduler policies

Select policy IDs through `.env`: `fifo`, `priority-aging`, `shortest-job-first`, or `least-slack` globally; `best-fit` for clusters; and `least-loaded`, `best-fit`, or `spread` locally. Priority aging uses `PULSEGRID_SCHEDULER_PRIORITY_AGING_INTERVAL_SECONDS`, which must be positive. See [`docs/scheduling-policies.md`](docs/scheduling-policies.md) for deterministic fallbacks.

## Metrics and verification

Set `PULSEGRID_ACTUATOR_PROMETHEUS_ENABLED=true` to enable the Prometheus endpoint, rebuild the control plane, then scrape `http://localhost:8080/actuator/prometheus`. Health remains at `/actuator/health`. Metrics use fixed names and bounded dimensions; they never label user, job, worker, command, image, or exception values.

The principal transition meters are:

- `pulsegrid.scheduler.decisions` and `pulsegrid.placement.attempts` for routing and worker-selection outcomes;
- `pulsegrid.attempt.lifecycle`, `pulsegrid.cancellations`, `pulsegrid.retries`, and `pulsegrid.dead_letters` for lifecycle and recovery;
- `pulsegrid.outbox.publish` and `pulsegrid.outbox.publish.attempts` for broker delivery;
- `pulsegrid.realtime.projections`, `pulsegrid.realtime.projection.lag`, `pulsegrid.realtime.sessions.active`, and `pulsegrid.realtime.delivery.failures` for dashboard delivery;
- `pulsegrid.worker.executions`, `pulsegrid.worker.execution.duration`, and `pulsegrid.worker.executions.running` inside worker processes.

Policy, outcome, reason, transition, and result tags use finite allowlists. IDs, email addresses, paths, destinations, exception messages, and other user-controlled values are never metric tags.

Run the release checks:

```powershell
cd backend
mvn test
mvn -DskipTests package
cd ..\frontend
npm ci
npm run build
npm run test:e2e
cd ..
git diff --check
docker compose config --quiet
```

Use `docker compose down` to stop while retaining data. `docker compose down -v` irreversibly resets the local database, broker, sessions, and artifacts; use it only when a clean local reset is intended. Failure and recovery exercises are documented in [`docs/failure-modes.md`](docs/failure-modes.md).
