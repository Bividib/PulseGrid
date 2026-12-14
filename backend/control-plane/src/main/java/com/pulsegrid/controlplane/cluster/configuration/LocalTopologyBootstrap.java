package com.pulsegrid.controlplane.cluster.configuration;

import com.pulsegrid.common.domain.WorkerStatus;
import com.pulsegrid.controlplane.cluster.registry.ConfiguredWorker;
import com.pulsegrid.controlplane.cluster.registry.WorkerRegistry;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

@Component
@ConditionalOnProperty(prefix = "pulsegrid.local-topology", name = "runtime-management-enabled", havingValue = "true")
public class LocalTopologyBootstrap implements ApplicationRunner {
    private final LocalTopologyStore topologyStore;
    private final NamedParameterJdbcTemplate jdbc;
    private final WorkerRegistry registry;
    private final LocalWorkerMessagingProvisioner messaging;

    public LocalTopologyBootstrap(LocalTopologyStore topologyStore, NamedParameterJdbcTemplate jdbc,
                                  WorkerRegistry registry, LocalWorkerMessagingProvisioner messaging) {
        this.topologyStore = topologyStore;
        this.jdbc = jdbc;
        this.registry = registry;
        this.messaging = messaging;
    }

    @Override
    public void run(ApplicationArguments args) {
        LocalTopology topology = topologyStore.read();
        for (var cluster : topology.clusters()) {
            int capacityChanged = jdbc.update("""
                    UPDATE clusters SET name=:name,description=:description,total_cpu=:cpu,
                        total_memory_mb=:memory,total_vram_mb=:vram,updated_at=CASE
                            WHEN total_cpu IS DISTINCT FROM :cpu
                              OR total_memory_mb IS DISTINCT FROM :memory
                              OR total_vram_mb IS DISTINCT FROM :vram
                            THEN :now ELSE updated_at END
                    WHERE id=:id AND region=:region
                      AND (name IS DISTINCT FROM :name OR description IS DISTINCT FROM :description
                           OR total_cpu IS DISTINCT FROM :cpu OR total_memory_mb IS DISTINCT FROM :memory
                           OR total_vram_mb IS DISTINCT FROM :vram)
                    """, new MapSqlParameterSource("id", cluster.id()).addValue("name", cluster.name())
                    .addValue("description", cluster.description()).addValue("cpu", cluster.cpu())
                    .addValue("memory", cluster.memoryMb()).addValue("vram", cluster.vramMb())
                    .addValue("region", cluster.region()).addValue("now", Timestamp.from(Instant.now())));
            if (capacityChanged > 0) {
                jdbc.update("""
                        INSERT INTO cluster_configuration_activity
                            (id,cluster_id,activity_type,description,created_at)
                        VALUES (:id,:clusterId,'CLUSTER_CAPACITY_UPDATED',:description,:now)
                        """, new MapSqlParameterSource("id", UUID.randomUUID()).addValue("clusterId", cluster.id())
                        .addValue("description", "Cluster capacity updated to " + cluster.cpu() + " vCPU, "
                                + (cluster.memoryMb() / 1024.0) + " GB RAM, " + (cluster.vramMb() / 1024.0) + " GB VRAM")
                        .addValue("now", Timestamp.from(Instant.now())));
            }
        }
        for (var worker : topology.workers()) {
            String region = topology.clusters().stream().filter(cluster -> cluster.id().equals(worker.clusterId()))
                    .findFirst().orElseThrow().region();
            if (worker.active()) {
                messaging.ensureWorker(region, worker.name());
            }
            boolean routingEnabled = worker.active() && worker.routingEnabled();
            String configuredStatus = !worker.active() ? "OFFLINE" : routingEnabled ? "STARTING" : "DRAINING";
            int changed = jdbc.update("""
                    INSERT INTO workers(id,cluster_id,name,status,total_cpu,total_memory_mb,total_vram_mb,tags,
                                        notes,routing_enabled,retired_at)
                    VALUES (:id,:clusterId,:name,:status,:cpu,:memory,:vram,CAST(:tags AS jsonb),:notes,:routing,NULL)
                    ON CONFLICT (id) DO UPDATE SET name=EXCLUDED.name,total_cpu=EXCLUDED.total_cpu,
                        total_memory_mb=EXCLUDED.total_memory_mb,total_vram_mb=EXCLUDED.total_vram_mb,
                        notes=EXCLUDED.notes,
                        routing_enabled=CASE WHEN workers.retired_at IS NOT NULL
                            THEN FALSE ELSE EXCLUDED.routing_enabled END,
                        retired_at=workers.retired_at,
                        status=CASE
                            WHEN workers.retired_at IS NOT NULL THEN workers.status
                            WHEN NOT :active AND workers.status = 'KILLED' THEN workers.status
                            WHEN NOT :active THEN 'OFFLINE'
                            WHEN NOT EXCLUDED.routing_enabled
                              AND workers.status IN ('READY','HEALTHY','STARTING') THEN 'DRAINING'
                            ELSE workers.status
                        END
                    """, new MapSqlParameterSource("id", worker.id()).addValue("clusterId", worker.clusterId())
                    .addValue("name", worker.name()).addValue("status", configuredStatus)
                    .addValue("cpu", worker.cpu()).addValue("memory", worker.memoryMb()).addValue("vram", worker.vramMb())
                    .addValue("tags", "{\"region\":\"" + region + "\"}").addValue("notes", worker.notes())
                    .addValue("routing", routingEnabled).addValue("active", worker.active()));
            try {
                var registered = registry.get(worker.id());
                if (!worker.active() && registered.status() != WorkerStatus.OFFLINE
                        && registered.status() != WorkerStatus.KILLED) {
                    registry.markOffline(worker.id());
                } else if (!routingEnabled && (registered.status().isSchedulable()
                        || registered.status() == WorkerStatus.STARTING)) {
                    registry.setRoutingEnabled(worker.id(), false);
                }
            } catch (IllegalArgumentException missing) {
                Boolean retired = jdbc.queryForObject(
                        "SELECT retired_at IS NOT NULL FROM workers WHERE id=:id",
                        new MapSqlParameterSource("id", worker.id()), Boolean.class);
                if (Boolean.TRUE.equals(retired)) continue;
                WorkerStatus persistedStatus = WorkerStatus.valueOf(jdbc.queryForObject(
                        "SELECT status FROM workers WHERE id=:id",
                        new MapSqlParameterSource("id", worker.id()), String.class));
                registry.addConfigured(new ConfiguredWorker(
                        worker.id(), worker.clusterId(), worker.name(), region,
                        persistedStatus,
                        worker.cpu(), worker.memoryMb(), worker.vramMb(), Map.of("region", region)));
            }
        }
    }
}
