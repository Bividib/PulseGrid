# Scaling Notes

Spring Session permits multiple HTTP instances to share authentication state. WebSocket ownership indexes are instance-local; multi-instance fan-out would need gateway affinity or user-sharded delivery. The durable projection cursor is currently appropriate for one active projector and would require leader election or partitioned ownership before horizontal projection scaling.

The first implementation keeps modules inside one control-plane app. The package layout preserves boundaries so the API, outbox publisher, global scheduler, regional managers, projection, realtime gateway, and recovery loops can later be extracted into independent services.

Global and regional schedulers currently rely on PostgreSQL row locks and bounded batches. Before horizontal scheduler replicas, prove lock contention and throughput with representative data; do not add replicas merely to increase polling. Exact-cluster and owner filters use stable tie-breakers and should be checked with `EXPLAIN (ANALYZE, BUFFERS)` before adding an index through a new Flyway migration.

Metrics deliberately avoid identifiers and free-form labels. State gauges refresh from PostgreSQL and retain the last good snapshot during transient failures; transition counters/timers should be recorded where the transition occurs. Artifact durability remains local-volume durability. Multi-host workers require shared/object storage or an artifact service before logs can be assumed available after rescheduling.
