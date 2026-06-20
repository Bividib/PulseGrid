# PulseGrid

PulseGrid is a local-first, event-driven distributed research job scheduler.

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
db/migrations          Flyway migrations mounted into the control plane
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
postgres -> postgres-migrate (Flyway V1/V2)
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

The workspace currently contains the project skeleton and source files. Maven is required to build the Java modules.
