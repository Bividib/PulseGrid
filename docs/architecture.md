# Architecture

PulseGrid starts as one modular control-plane service plus multiple worker-agent processes.

PostgreSQL stores durable truth. Solace PubSub+ carries commands and events. Worker agents run containers and send lifecycle signals through Solace; regional managers validate and persist those signals.

Infrastructure initialization is part of Compose:

```text
postgres -> postgres-migrate -> control-plane
solace -> solace-init -> control-plane/workers
```

`postgres-migrate` runs Flyway before application startup. `solace-init` uses SEMP v2 to create the `pulsegrid` Message VPN, client identities, queues, subscriptions, and dead-message routing.

Local endpoints:

```text
PostgreSQL:     localhost:5432
Solace SEMP/UI: http://localhost:8081
Solace SMF:     localhost:55555
Control plane:  http://localhost:8080
Frontend:       http://localhost:5173
```
