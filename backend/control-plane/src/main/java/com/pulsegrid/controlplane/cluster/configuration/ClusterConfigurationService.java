package com.pulsegrid.controlplane.cluster.configuration;

import com.pulsegrid.common.domain.WorkerStatus;
import com.pulsegrid.controlplane.api.BadRequestException;
import com.pulsegrid.controlplane.cluster.registry.ConfiguredWorker;
import com.pulsegrid.controlplane.cluster.registry.WorkerRegistry;
import com.pulsegrid.controlplane.cluster.registry.WorkerView;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

@Service
public class ClusterConfigurationService {
    private static final Logger LOGGER = LoggerFactory.getLogger(ClusterConfigurationService.class);
    private final NamedParameterJdbcTemplate jdbc;
    private final WorkerRegistry registry;
    private final LocalTopologyStore topology;
    private final LocalWorkerProcessService processes;
    private final LocalWorkerMessagingProvisioner messaging;
    private final Clock clock;

    public ClusterConfigurationService(
            NamedParameterJdbcTemplate jdbc,
            WorkerRegistry registry,
            LocalTopologyStore topology,
            LocalWorkerProcessService processes,
            LocalWorkerMessagingProvisioner messaging,
            Clock clock) {
        this.jdbc = jdbc;
        this.registry = registry;
        this.topology = topology;
        this.processes = processes;
        this.messaging = messaging;
        this.clock = clock;
    }

    public Configuration get(UUID clusterId) {
        ClusterDetails cluster = jdbc.query("""
                SELECT id,name,region,description,total_cpu,total_memory_mb,total_vram_mb,created_at,updated_at
                FROM clusters WHERE id=:id
                """, new MapSqlParameterSource("id", clusterId), rs -> {
            if (!rs.next()) throw new NoSuchElementException("Cluster was not found.");
            return new ClusterDetails(
                    rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("region"),
                    rs.getString("description"), rs.getInt("total_cpu"), rs.getInt("total_memory_mb"),
                    valueOrZero(rs.getObject("total_vram_mb", Integer.class)),
                    rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("updated_at").toInstant());
        });
        List<WorkerRow> workers = jdbc.query("""
                SELECT id,name,status,total_cpu,total_memory_mb,total_vram_mb,notes,routing_enabled
                FROM workers WHERE cluster_id=:id AND retired_at IS NULL ORDER BY name
                """, new MapSqlParameterSource("id", clusterId), (rs, row) -> {
            UUID workerId = rs.getObject("id", UUID.class);
            WorkerView live = null;
            try { live = registry.view(workerId); } catch (IllegalArgumentException ignored) {}
            String status = live == null ? rs.getString("status") : live.status().name();
            boolean stale = live == null || live.stale();
            return new WorkerRow(workerId, rs.getString("name"), status, stale,
                    rs.getInt("total_cpu"), rs.getInt("total_memory_mb"),
                    valueOrZero(rs.getObject("total_vram_mb", Integer.class)),
                    rs.getString("notes"), rs.getBoolean("routing_enabled"),
                    live != null && live.busy());
        });
        List<Activity> activity = jdbc.query("""
                SELECT a.id,a.activity_type,a.description,a.created_at,
                       COALESCE(u.display_name,u.email,'PulseGrid Team') actor
                FROM cluster_configuration_activity a
                LEFT JOIN users u ON u.id=a.actor_id
                WHERE a.cluster_id=:id ORDER BY a.created_at DESC LIMIT 20
                """, new MapSqlParameterSource("id", clusterId),
                (rs, row) -> new Activity(rs.getObject("id", UUID.class),
                        rs.getString("activity_type"), rs.getString("description"),
                        rs.getString("actor"), rs.getTimestamp("created_at").toInstant()));
        int allocatedCpu = workers.stream().filter(ClusterConfigurationService::countsTowardCapacity).mapToInt(WorkerRow::cpu).sum();
        int allocatedMemory = workers.stream().filter(ClusterConfigurationService::countsTowardCapacity).mapToInt(WorkerRow::memoryMb).sum();
        int allocatedVram = workers.stream().filter(ClusterConfigurationService::countsTowardCapacity).mapToInt(WorkerRow::vramMb).sum();
        return new Configuration(cluster, workers,
                new Capacity(cluster.cpu(), cluster.memoryMb(), cluster.vramMb(),
                        allocatedCpu, allocatedMemory, allocatedVram,
                        cluster.cpu() - allocatedCpu, cluster.memoryMb() - allocatedMemory,
                        cluster.vramMb() - allocatedVram),
                activity);
    }

    static boolean countsTowardCapacity(WorkerRow worker) {
        return !"KILLED".equalsIgnoreCase(worker.status());
    }

    @Transactional
    public Configuration updateMetadata(UUID requester, UUID clusterId, UpdateCluster request) {
        String name = clean(request.name(), "Display name", 100);
        String description = cleanOptional(request.description(), 500);
        int changed = jdbc.update("""
                UPDATE clusters SET name=:name,description=:description,updated_at=:now WHERE id=:id
                """, new MapSqlParameterSource()
                .addValue("id", clusterId).addValue("name", name).addValue("description", description)
                .addValue("now", Timestamp.from(clock.instant())));
        if (changed == 0) throw new NoSuchElementException("Cluster was not found.");
        topology.updateCluster(clusterId, name, description);
        activity(clusterId, null, "CLUSTER_UPDATED", "Basic cluster information updated", requester);
        return get(clusterId);
    }

    @Transactional
    public Configuration addWorker(UUID requester, UUID clusterId, AddWorker request) {
        String name = clean(request.name(), "Worker name", 80);
        if (!name.matches("[a-z0-9][a-z0-9-]{1,78}[a-z0-9]")) {
            throw new BadRequestException("Worker name must use lowercase letters, numbers, and hyphens.");
        }
        requirePositive(request.cpu(), "CPU");
        requirePositive(request.memoryMb(), "RAM");
        if (request.vramMb() < 0) throw new BadRequestException("VRAM cannot be negative.");
        List<UUID> lockedCluster = jdbc.query("SELECT id FROM clusters WHERE id=:id FOR UPDATE",
                new MapSqlParameterSource("id", clusterId),
                (resultSet, rowNumber) -> resultSet.getObject("id", UUID.class));
        if (lockedCluster.isEmpty()) throw new NoSuchElementException("Cluster was not found.");
        Configuration current = get(clusterId);
        if (request.cpu() > current.capacity().remainingCpu()
                || request.memoryMb() > current.capacity().remainingMemoryMb()
                || request.vramMb() > current.capacity().remainingVramMb()) {
            throw new BadRequestException("The worker exceeds one or more remaining cluster capacity limits.");
        }
        UUID workerId = UUID.randomUUID();
        Instant now = clock.instant();
        WorkerStatus initialStatus = request.startOnSubmit() ? WorkerStatus.STARTING : WorkerStatus.OFFLINE;
        boolean routingEnabled = request.startOnSubmit();
        try {
            jdbc.update("""
                    INSERT INTO workers(id,cluster_id,name,status,total_cpu,total_memory_mb,total_vram_mb,
                                        tags,notes,routing_enabled,created_at,updated_at)
                    VALUES (:id,:clusterId,:name,:status,:cpu,:memory,:vram,
                            CAST(:tags AS jsonb),:notes,:routing,:now,:now)
                    """, new MapSqlParameterSource()
                    .addValue("id", workerId).addValue("clusterId", clusterId).addValue("name", name)
                    .addValue("status", initialStatus.name()).addValue("routing", routingEnabled)
                    .addValue("cpu", request.cpu()).addValue("memory", request.memoryMb())
                    .addValue("vram", request.vramMb()).addValue("tags", "{\"region\":\"" + current.cluster().region() + "\"}")
                    .addValue("notes", cleanOptional(request.notes(), 500)).addValue("now", Timestamp.from(now)));
        } catch (DuplicateKeyException exception) {
            throw new BadRequestException("A worker with that identity already exists.");
        }
        var definition = new LocalTopology.WorkerDefinition(
                workerId, clusterId, name, request.cpu(), request.memoryMb(), request.vramMb(),
                cleanOptional(request.notes(), 500), routingEnabled, request.startOnSubmit());
        boolean processStarted = false;
        boolean topologyAdded = false;
        boolean registryAdded = false;
        boolean messagingCreated = false;
        try {
            messagingCreated = messaging.ensureWorker(current.cluster().region(), name);
            if (request.startOnSubmit()) {
                processes.start(definition, current.cluster().region());
                processStarted = true;
            }
            topology.addWorker(definition);
            topologyAdded = true;
            registry.addConfigured(new ConfiguredWorker(
                    workerId, clusterId, name, current.cluster().region(), initialStatus,
                    request.cpu(), request.memoryMb(), request.vramMb(),
                    Map.of("region", current.cluster().region())));
            registryAdded = true;
            activity(clusterId, workerId, "WORKER_ADDED", "Worker " + name + " added", requester);
        } catch (RuntimeException exception) {
            if (processStarted) suppressCleanupFailure(exception, () -> processes.stop(workerId, name));
            if (registryAdded) suppressCleanupFailure(exception, () -> registry.retire(workerId));
            if (topologyAdded) suppressCleanupFailure(exception, () -> topology.removeWorker(workerId));
            if (messagingCreated) suppressCleanupFailure(exception,
                    () -> messaging.removeWorker(current.cluster().region(), name));
            throw exception;
        }
        return get(clusterId);
    }

    @Transactional
    public Configuration setRouting(UUID requester, UUID clusterId, UUID workerId, boolean enabled) {
        WorkerIdentity worker = requireWorker(clusterId, workerId);
        WorkerStatus currentStatus = registry.get(workerId).status();
        if (enabled && currentStatus == WorkerStatus.READY) {
            return get(clusterId);
        }
        if (!enabled && (currentStatus == WorkerStatus.DRAINING || currentStatus == WorkerStatus.DRAINED)) {
            return get(clusterId);
        }
        if (enabled && !processes.isRunning(workerId, worker.name())) {
            throw new BadRequestException("Start the worker before enabling routing.");
        }
        if (enabled && currentStatus != WorkerStatus.DRAINING && currentStatus != WorkerStatus.DRAINED) {
            throw new BadRequestException("Routing can be enabled only for a draining or drained worker.");
        }
        if (!enabled && currentStatus != WorkerStatus.READY && currentStatus != WorkerStatus.UNHEALTHY
                && currentStatus != WorkerStatus.STARTING) {
            throw new BadRequestException("This worker cannot begin draining from its current state.");
        }
        var state = registry.setRoutingEnabled(workerId, enabled);
        jdbc.update("UPDATE workers SET routing_enabled=:enabled,status=:status,updated_at=:now WHERE id=:id",
                new MapSqlParameterSource("id", workerId).addValue("enabled", enabled)
                        .addValue("status", state.status().name())
                        .addValue("now", Timestamp.from(clock.instant())));
        topology.updateWorker(workerId, value -> new LocalTopology.WorkerDefinition(
                value.id(), value.clusterId(), value.name(), value.cpu(), value.memoryMb(), value.vramMb(),
                value.notes(), enabled, value.active()));
        activity(clusterId, workerId, enabled ? "ROUTING_ENABLED" : "ROUTING_DISABLED",
                "Routing " + (enabled ? "enabled" : "disabled") + " on " + worker.name(), requester);
        return get(clusterId);
    }

    @Transactional
    public Configuration removeWorker(UUID requester, UUID clusterId, UUID workerId) {
        WorkerIdentity worker = requireWorker(clusterId, workerId);
        Instant now = clock.instant();
        int fenced = jdbc.update("""
                UPDATE workers SET routing_enabled=FALSE,status='KILLING',updated_at=:now
                WHERE id=:id AND retired_at IS NULL
                """, new MapSqlParameterSource("id", workerId).addValue("now", Timestamp.from(now)));
        if (fenced == 0) {
            throw new NoSuchElementException("Worker was not found in this cluster.");
        }
        Integer activeAttempts = jdbc.queryForObject("""
                SELECT count(*) FROM job_attempts
                WHERE worker_id=:id AND status IN ('ASSIGNED','STARTING','RUNNING')
                """, new MapSqlParameterSource("id", workerId), Integer.class);
        if (activeAttempts != null && activeAttempts > 0) {
            throw new BadRequestException("Drain the worker and wait for its active job to finish before deleting it.");
        }
        jdbc.update("""
                UPDATE workers SET retired_at=:now,routing_enabled=FALSE,status='KILLED',updated_at=:now WHERE id=:id
                """, new MapSqlParameterSource("id", workerId).addValue("now", Timestamp.from(now)));
        activity(clusterId, workerId, "WORKER_REMOVED", "Worker " + worker.name() + " removed", requester);
        Configuration result = get(clusterId);
        afterCommit(() -> cleanupRetiredWorker(workerId, worker));
        return result;
    }

    private WorkerIdentity requireWorker(UUID clusterId, UUID workerId) {
        return jdbc.query("""
                SELECT w.id,w.name,c.region FROM workers w
                JOIN clusters c ON c.id=w.cluster_id
                WHERE w.id=:id AND w.cluster_id=:clusterId AND w.retired_at IS NULL
                """, new MapSqlParameterSource("id", workerId).addValue("clusterId", clusterId), rs -> {
            if (!rs.next()) throw new NoSuchElementException("Worker was not found in this cluster.");
            return new WorkerIdentity(rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("region"));
        });
    }

    private void afterCommit(Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            action.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                action.run();
            }
        });
    }

    private void cleanupRetiredWorker(UUID workerId, WorkerIdentity worker) {
        cleanup("stop process for " + worker.name(), () -> processes.stop(workerId, worker.name()));
        cleanup("retire registry entry for " + worker.name(), () -> registry.retire(workerId));
        cleanup("remove topology entry for " + worker.name(), () -> topology.removeWorker(workerId));
        cleanup("remove broker resources for " + worker.name(),
                () -> messaging.removeWorker(worker.region(), worker.name()));
    }

    private void cleanup(String operation, Runnable action) {
        try {
            action.run();
        } catch (RuntimeException exception) {
            LOGGER.warn("Could not {} after durable worker retirement.", operation, exception);
        }
    }

    private void activity(UUID clusterId, UUID workerId, String type, String description, UUID actor) {
        jdbc.update("""
                INSERT INTO cluster_configuration_activity
                    (id,cluster_id,worker_id,activity_type,description,actor_id,created_at)
                VALUES (:id,:clusterId,:workerId,:type,:description,:actor,:now)
                """, new MapSqlParameterSource("id", UUID.randomUUID()).addValue("clusterId", clusterId)
                .addValue("workerId", workerId).addValue("type", type).addValue("description", description)
                .addValue("actor", actor).addValue("now", Timestamp.from(clock.instant())));
    }

    private static int valueOrZero(Integer value) { return value == null ? 0 : value; }
    private static void suppressCleanupFailure(RuntimeException original, Runnable cleanup) {
        try {
            cleanup.run();
        } catch (RuntimeException cleanupFailure) {
            original.addSuppressed(cleanupFailure);
        }
    }
    private static void requirePositive(int value, String label) {
        if (value <= 0) throw new BadRequestException(label + " must be greater than zero.");
    }
    private static String clean(String value, String label, int maximum) {
        if (value == null || value.isBlank()) throw new BadRequestException(label + " is required.");
        String cleaned = value.trim();
        if (cleaned.length() > maximum) throw new BadRequestException(label + " is too long.");
        return cleaned;
    }
    private static String cleanOptional(String value, int maximum) {
        String cleaned = value == null ? "" : value.trim();
        if (cleaned.length() > maximum) throw new BadRequestException("Notes are too long.");
        return cleaned;
    }

    public record Configuration(ClusterDetails cluster, List<WorkerRow> workers, Capacity capacity, List<Activity> activity) {}
    public record ClusterDetails(UUID clusterId, String name, String region, String description,
                                 int cpu, int memoryMb, int vramMb, Instant createdAt, Instant updatedAt) {}
    public record WorkerRow(UUID workerId, String name, String status, boolean stale, int cpu, int memoryMb,
                            int vramMb, String notes, boolean routingEnabled, boolean busy) {}
    public record Capacity(int cpu, int memoryMb, int vramMb, int allocatedCpu, int allocatedMemoryMb,
                           int allocatedVramMb, int remainingCpu, int remainingMemoryMb, int remainingVramMb) {}
    public record Activity(UUID activityId, String type, String description, String actor, Instant createdAt) {}
    public record UpdateCluster(String name, String description) {}
    public record AddWorker(String name, int cpu, int memoryMb, int vramMb, String notes, boolean startOnSubmit) {}
    private record WorkerIdentity(UUID id, String name, String region) {}
}
