package com.pulsegrid.controlplane.worker;

import com.pulsegrid.controlplane.api.BadRequestException;
import com.pulsegrid.controlplane.cluster.configuration.ClusterConfigurationService;
import com.pulsegrid.controlplane.cluster.configuration.LocalTopology;
import com.pulsegrid.controlplane.cluster.configuration.LocalTopologyStore;
import com.pulsegrid.controlplane.cluster.configuration.LocalWorkerProcessService;
import com.pulsegrid.controlplane.cluster.registry.WorkerRegistry;
import com.pulsegrid.controlplane.cluster.registry.WorkerView;
import com.pulsegrid.controlplane.persistence.JsonbMapper;
import com.pulsegrid.common.domain.WorkerStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

@Service
public class WorkerDetailService {
    private final NamedParameterJdbcTemplate jdbc;
    private final WorkerRegistry registry;
    private final ClusterConfigurationService clusterConfiguration;
    private final LocalTopologyStore topology;
    private final LocalWorkerProcessService processes;
    private final JsonbMapper json;
    private final Clock clock;

    public WorkerDetailService(NamedParameterJdbcTemplate jdbc, WorkerRegistry registry,
                               ClusterConfigurationService clusterConfiguration, LocalTopologyStore topology,
                               LocalWorkerProcessService processes, JsonbMapper json, Clock clock) {
        this.jdbc = jdbc;
        this.registry = registry;
        this.clusterConfiguration = clusterConfiguration;
        this.topology = topology;
        this.processes = processes;
        this.json = json;
        this.clock = clock;
    }

    public Detail detail(UUID workerId) {
        WorkerView live = registry.view(workerId);
        WorkerRecord configured = record(workerId);
        List<JobRow> recentJobs = jobs(workerId, 5);
        double availability = availability(workerId);
        return new Detail(live, configured.clusterName(), configured.displayLabel(), configured.notes(),
                configured.routingEnabled(), activeInTopology(workerId), configured.tags(), recentJobs,
                availability, processes.isRunning(workerId, configured.workerName()));
    }

    public Configuration configuration(UUID workerId) {
        WorkerRecord worker = record(workerId);
        return new Configuration(worker.workerId(), worker.workerName(), worker.displayLabel(), worker.notes(),
                worker.clusterId(), worker.clusterName(), worker.region(), worker.routingEnabled(),
                activeInTopology(workerId), worker.tags(), activity(workerId));
    }

    @Transactional
    public Configuration update(UUID requester, UUID workerId, Update request) {
        WorkerRecord worker = record(workerId);
        String displayLabel = cleanOptional(request.displayLabel(), 100, "Display label");
        String notes = cleanOptional(request.notes(), 500, "Notes");
        Map<String, String> tags = cleanTags(request.tags());
        jdbc.update("""
                UPDATE workers SET display_label=:label,notes=:notes,tags=:tags,updated_at=:now WHERE id=:id
                """, new MapSqlParameterSource("id", workerId).addValue("label", displayLabel)
                .addValue("notes", notes).addValue("tags", json.toJsonb(tags))
                .addValue("now", Timestamp.from(clock.instant())));
        topology.updateWorker(workerId, current -> new LocalTopology.WorkerDefinition(
                current.id(), current.clusterId(), current.name(), current.cpu(), current.memoryMb(), current.vramMb(),
                notes, current.routingEnabled(), request.startOnBoot()));
        activity(worker.clusterId(), workerId, "WORKER_CONFIGURATION_UPDATED",
                "Worker configuration, startup preference, or tags updated", requester);
        return configuration(workerId);
    }

    public Configuration drain(UUID requester, UUID workerId) {
        WorkerRecord worker = record(workerId);
        if (!processes.isRunning(workerId, worker.workerName())) {
            throw new BadRequestException("The worker is not running and cannot be drained.");
        }
        if (worker.status() == WorkerStatus.DRAINING || worker.status() == WorkerStatus.DRAINED) {
            return configuration(workerId);
        }
        if (worker.status() != WorkerStatus.READY && worker.status() != WorkerStatus.UNHEALTHY) {
            throw new BadRequestException("Only a ready worker can begin draining.");
        }
        clusterConfiguration.setRouting(requester, worker.clusterId(), workerId, false);
        return configuration(workerId);
    }

    public Configuration enable(UUID requester, UUID workerId) {
        WorkerRecord worker = record(workerId);
        if (!processes.isRunning(workerId, worker.workerName())) {
            throw new BadRequestException("Start the worker before enabling routing.");
        }
        if (worker.status() != WorkerStatus.DRAINED && worker.status() != WorkerStatus.DRAINING) {
            throw new BadRequestException("Routing can be enabled only for a draining or drained worker.");
        }
        clusterConfiguration.setRouting(requester, worker.clusterId(), workerId, true);
        return configuration(workerId);
    }

    public Configuration start(UUID requester, UUID workerId) {
        WorkerRecord worker = record(workerId);
        if (processes.isRunning(workerId, worker.workerName())) {
            throw new BadRequestException("The worker process is already running.");
        }
        if (!worker.status().isStopped() && worker.status() != WorkerStatus.UNKNOWN) {
            throw new BadRequestException("Only a stopped worker can be started.");
        }
        LocalTopology.WorkerDefinition definition = topology.read().workers().stream()
                .filter(value -> value.id().equals(workerId)).findFirst()
                .orElseThrow(() -> new NoSuchElementException("Worker is missing from the local topology."));
        Instant now = clock.instant();
        try {
            registry.markStarting(workerId);
            jdbc.update("UPDATE workers SET status='STARTING',routing_enabled=TRUE,last_status_change_at=:now,updated_at=:now WHERE id=:id",
                    new MapSqlParameterSource("id", workerId).addValue("now", Timestamp.from(now)));
            topology.updateWorker(workerId, current -> new LocalTopology.WorkerDefinition(
                    current.id(), current.clusterId(), current.name(), current.cpu(), current.memoryMb(), current.vramMb(),
                    current.notes(), true, true));
            processes.start(definition, worker.region());
        } catch (RuntimeException failure) {
            suppressFailure(failure, () -> topology.updateWorker(workerId, ignored -> definition));
            suppressFailure(failure, () -> registry.markOffline(workerId));
            suppressFailure(failure, () -> jdbc.update(
                    "UPDATE workers SET status='OFFLINE',routing_enabled=FALSE,last_status_change_at=:now,updated_at=:now WHERE id=:id",
                    new MapSqlParameterSource("id", workerId).addValue("now", Timestamp.from(clock.instant()))));
            throw failure;
        }
        activity(worker.clusterId(), workerId, "WORKER_STARTING", "Worker process launch requested", requester);
        return configuration(workerId);
    }

    public Configuration kill(UUID requester, UUID workerId) {
        WorkerRecord worker = record(workerId);
        if (worker.status() == WorkerStatus.KILLED || worker.status() == WorkerStatus.OFFLINE) {
            return configuration(workerId);
        }
        Instant now = clock.instant();
        registry.markKilling(workerId);
        jdbc.update("UPDATE workers SET status='KILLING',routing_enabled=FALSE,last_status_change_at=:now,updated_at=:now WHERE id=:id",
                new MapSqlParameterSource("id", workerId).addValue("now", Timestamp.from(now)));
        topology.updateWorker(workerId, current -> new LocalTopology.WorkerDefinition(
                current.id(), current.clusterId(), current.name(), current.cpu(), current.memoryMb(), current.vramMb(),
                current.notes(), false, false));
        processes.kill(workerId, worker.workerName());
        registry.markKilled(workerId);
        jdbc.update("UPDATE workers SET status='KILLED',routing_enabled=FALSE,last_status_change_at=:now,updated_at=:now WHERE id=:id",
                new MapSqlParameterSource("id", workerId).addValue("now", Timestamp.from(clock.instant())));
        activity(worker.clusterId(), workerId, "WORKER_KILLED",
                "Worker process and active execution containers force-stopped", requester);
        return configuration(workerId);
    }

    public LocalWorkerProcessService.LogTail logs(UUID workerId, int maximumLines) {
        WorkerRecord worker = record(workerId);
        return processes.logs(worker.workerName(), maximumLines);
    }

    private List<JobRow> jobs(UUID workerId, int limit) {
        return jdbc.query("""
                SELECT * FROM (
                    SELECT DISTINCT ON (j.id) j.id,s.name,a.status,a.attempt_number,a.started_at,a.finished_at,
                           a.id attempt_id,a.container_id
                    FROM job_attempts a
                    JOIN jobs j ON j.id=a.job_id
                    JOIN job_submissions s ON s.id=j.submission_id
                    WHERE a.worker_id=:workerId
                    ORDER BY j.id,a.attempt_number DESC
                ) latest
                ORDER BY COALESCE(started_at,finished_at) DESC NULLS LAST
                LIMIT :limit
                """, new MapSqlParameterSource("workerId", workerId).addValue("limit", limit),
                (rs, row) -> new JobRow(rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("status"),
                        rs.getInt("attempt_number"), instant(rs.getTimestamp("started_at")),
                        instant(rs.getTimestamp("finished_at")), rs.getObject("attempt_id", UUID.class),
                        rs.getString("container_id")));
    }

    private List<Activity> activity(UUID workerId) {
        return jdbc.query("""
                SELECT a.id,a.activity_type,a.description,a.created_at,
                       COALESCE(u.display_name,u.email,'PulseGrid') actor
                FROM cluster_configuration_activity a
                LEFT JOIN users u ON u.id=a.actor_id
                WHERE a.worker_id=:workerId ORDER BY a.created_at DESC LIMIT 30
                """, new MapSqlParameterSource("workerId", workerId),
                (rs, row) -> new Activity(rs.getObject("id", UUID.class), rs.getString("activity_type"),
                        rs.getString("description"), rs.getString("actor"), rs.getTimestamp("created_at").toInstant()));
    }

    private WorkerRecord record(UUID workerId) {
        return jdbc.query("""
                SELECT w.id,w.cluster_id,w.name,w.display_label,w.notes,w.routing_enabled,w.tags::text,w.status,
                       c.name cluster_name,c.region
                FROM workers w JOIN clusters c ON c.id=w.cluster_id
                WHERE w.id=:id AND w.retired_at IS NULL
                """, new MapSqlParameterSource("id", workerId), rs -> {
            if (!rs.next()) throw new NoSuchElementException("Worker was not found.");
            return new WorkerRecord(rs.getObject("id", UUID.class), rs.getObject("cluster_id", UUID.class),
                    rs.getString("name"), rs.getString("display_label"), rs.getString("notes"),
                    rs.getBoolean("routing_enabled"), json.readStringMap(rs.getString("tags")),
                    rs.getString("cluster_name"), rs.getString("region"), WorkerStatus.valueOf(rs.getString("status")));
        });
    }

    private boolean activeInTopology(UUID workerId) {
        return topology.read().workers().stream().filter(value -> value.id().equals(workerId))
                .findFirst().map(LocalTopology.WorkerDefinition::active).orElse(false);
    }

    private double availability(UUID workerId) {
        Instant from = clock.instant().minus(Duration.ofHours(24));
        return jdbc.query("""
                SELECT CASE WHEN count(*)=0 THEN 0 ELSE
                       100.0*count(*) FILTER (WHERE value<=10)/count(*) END
                FROM metric_samples
                WHERE scope_type='worker' AND scope_id=:id AND metric='heartbeat_age_seconds' AND sampled_at>=:from
                """, new MapSqlParameterSource("id", workerId).addValue("from", Timestamp.from(from)), rs -> {
            rs.next();
            return rs.getDouble(1);
        });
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

    private Map<String, String> cleanTags(Map<String, String> supplied) {
        if (supplied == null || supplied.isEmpty()) return Map.of();
        if (supplied.size() > 20) throw new BadRequestException("A worker can have at most 20 tags.");
        Map<String, String> result = new LinkedHashMap<>();
        supplied.forEach((key, value) -> {
            String cleanKey = cleanRequired(key, 40, "Tag key");
            String cleanValue = cleanRequired(value, 100, "Tag value");
            result.put(cleanKey, cleanValue);
        });
        return Map.copyOf(result);
    }

    private String cleanRequired(String value, int maximum, String label) {
        String cleaned = cleanOptional(value, maximum, label);
        if (cleaned.isBlank()) throw new BadRequestException(label + " cannot be blank.");
        return cleaned;
    }

    private String cleanOptional(String value, int maximum, String label) {
        String cleaned = value == null ? "" : value.trim();
        if (cleaned.length() > maximum) throw new BadRequestException(label + " is too long.");
        return cleaned;
    }

    private static Instant instant(Timestamp value) {
        return value == null ? null : value.toInstant();
    }

    private static void suppressFailure(RuntimeException original, Runnable compensation) {
        try {
            compensation.run();
        } catch (RuntimeException compensationFailure) {
            original.addSuppressed(compensationFailure);
        }
    }

    public record Detail(WorkerView worker, String clusterName, String displayLabel, String notes,
                         boolean routingEnabled, boolean startOnBoot, Map<String, String> tags,
                         List<JobRow> recentJobs, double availability24hPercent,
                         boolean processRunning) {
    }

    public record Configuration(UUID workerId, String workerName, String displayLabel, String notes,
                                UUID clusterId, String clusterName, String region, boolean routingEnabled,
                                boolean startOnBoot, Map<String, String> tags, List<Activity> activity) {
    }

    public record Update(String displayLabel, String notes, boolean startOnBoot, Map<String, String> tags) {
    }

    public record JobRow(UUID id, String name, String status, int attemptNumber, Instant startedAt,
                         Instant finishedAt, UUID attemptId, String containerId) {
    }

    public record Activity(UUID activityId, String type, String description, String actor, Instant createdAt) {
    }

    private record WorkerRecord(UUID workerId, UUID clusterId, String workerName, String displayLabel,
                                String notes, boolean routingEnabled, Map<String, String> tags,
                                String clusterName, String region, WorkerStatus status) {
    }
}
