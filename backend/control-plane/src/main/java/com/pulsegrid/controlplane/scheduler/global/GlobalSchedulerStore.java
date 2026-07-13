package com.pulsegrid.controlplane.scheduler.global;

import com.fasterxml.jackson.databind.JsonNode;
import com.pulsegrid.common.domain.AttemptStatus;
import com.pulsegrid.common.domain.ClusterStatus;
import com.pulsegrid.common.domain.JobStatus;
import com.pulsegrid.common.domain.OutboxStatus;
import com.pulsegrid.common.domain.RegionMode;
import com.pulsegrid.common.events.EventEnvelope;
import com.pulsegrid.common.messaging.MessageTypes;
import com.pulsegrid.common.messaging.TopicNames;
import com.pulsegrid.common.messaging.commands.PlaceAttemptCommand;
import com.pulsegrid.common.resources.ResourceProfile;
import com.pulsegrid.common.scheduling.RegionConstraint;
import com.pulsegrid.controlplane.persistence.JsonbMapper;
import com.pulsegrid.controlplane.scheduler.policy.ClusterCandidate;
import com.pulsegrid.controlplane.scheduler.policy.ClusterChoice;
import com.pulsegrid.controlplane.scheduler.policy.JobCandidate;
import com.pulsegrid.controlplane.persistence.SqlLoader;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Repository
public class GlobalSchedulerStore implements GlobalSchedulerRepository {
    private static final int DEFAULT_JOB_LOCK_LIMIT = 50;

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final JsonbMapper jsonbMapper;
    private final SqlLoader sqlLoader;
    private final Clock clock;
    private final GlobalSchedulerProperties properties;

    public GlobalSchedulerStore(
            NamedParameterJdbcTemplate jdbcTemplate,
            JsonbMapper jsonbMapper,
            SqlLoader sqlLoader,
            Clock clock,
            GlobalSchedulerProperties properties
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.jsonbMapper = jsonbMapper;
        this.sqlLoader = sqlLoader;
        this.clock = clock;
        this.properties = properties;
    }

    @Override
    public List<JobCandidate> lockEligibleJobs() {
        return jdbcTemplate.query(
                sqlLoader.load("scheduler/lock-eligible-jobs.sql"),
                new MapSqlParameterSource("limit", DEFAULT_JOB_LOCK_LIMIT),
                (resultSet, rowNumber) -> new JobCandidate(
                        resultSet.getObject("id", UUID.class),
                        resultSet.getObject("submission_id", UUID.class),
                        JobStatus.valueOf(resultSet.getString("status")),
                        instant(resultSet.getTimestamp("queued_at")),
                        instant(resultSet.getTimestamp("next_retry_at")),
                        resultSet.getInt("priority"),
                        resultSet.getObject("estimated_runtime_seconds", Integer.class),
                        instant(resultSet.getTimestamp("deadline_at")),
                        new RegionConstraint(
                                RegionMode.valueOf(resultSet.getString("region_mode")),
                                resultSet.getString("preferred_region")
                        ),
                        ResourceProfile.of(
                                resultSet.getInt("requested_cpu"),
                                resultSet.getInt("requested_memory_mb"),
                                resultSet.getObject("requested_vram_mb", Integer.class)
                        ),
                        jsonbMapper.readStringMap(resultSet.getString("tags"))
                )
        );
    }

    @Override
    public List<ClusterCandidate> findCandidateClusters() {
        return jdbcTemplate.query(
                sqlLoader.load("scheduler/find-candidate-clusters.sql"),
                new MapSqlParameterSource(),
                (resultSet, rowNumber) -> clusterCandidate(resultSet)
        );
    }

    @Override
    public void route(JobCandidate job, ClusterChoice cluster) {
        RouteJobDetails details = loadRouteDetails(job.jobId());
        int attemptNumber = nextAttemptNumber(job.jobId());
        UUID attemptId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        UUID outboxId = UUID.randomUUID();
        Instant now = clock.instant();

        jdbcTemplate.update(
                sqlLoader.load("scheduler/insert-routed-attempt.sql"),
                new MapSqlParameterSource()
                        .addValue("attemptId", attemptId)
                        .addValue("jobId", job.jobId())
                        .addValue("attemptNumber", attemptNumber)
                        .addValue("status", AttemptStatus.ROUTED_TO_CLUSTER.name())
                        .addValue("clusterId", cluster.clusterId())
                        .addValue("createdAt", timestamp(now))
                        .addValue("updatedAt", timestamp(now))
        );

        int updated = jdbcTemplate.update(
                sqlLoader.load("scheduler/update-job-routed.sql"),
                new MapSqlParameterSource()
                        .addValue("status", JobStatus.ROUTED.name())
                        .addValue("attemptId", attemptId)
                        .addValue("routedAt", timestamp(now))
                        .addValue("updatedAt", timestamp(now))
                        .addValue("jobId", job.jobId())
        );
        if (updated != 1) {
            throw new IllegalStateException("Job " + job.jobId() + " was no longer eligible for routing.");
        }

        jdbcTemplate.update(
                sqlLoader.load("scheduler/insert-job-routed-event.sql"),
                new MapSqlParameterSource()
                        .addValue("eventId", eventId)
                        .addValue("jobId", job.jobId())
                        .addValue("attemptId", attemptId)
                        .addValue("eventType", "job.routed")
                        .addValue("payload", jsonbMapper.toJsonb(Map.of(
                                "attemptId", attemptId,
                                "attemptNumber", attemptNumber,
                                "clusterId", cluster.clusterId(),
                                "region", cluster.region()
                        )))
                        .addValue("createdAt", timestamp(now))
        );

        PlaceAttemptCommand command = new PlaceAttemptCommand(
                job.jobId(),
                attemptId,
                attemptNumber,
                cluster.clusterId(),
                cluster.region(),
                details.image(),
                details.command(),
                details.environment(),
                job.resources().cpu(),
                job.resources().memoryMb(),
                job.resources().vramMb(),
                details.timeoutSeconds(),
                job.tags()
        );
        EventEnvelope<PlaceAttemptCommand> envelope = new EventEnvelope<>(
                outboxId,
                MessageTypes.PLACE_ATTEMPT,
                "v1",
                job.jobId(),
                now,
                command
        );

        jdbcTemplate.update(
                sqlLoader.load("scheduler/insert-place-attempt-outbox.sql"),
                new MapSqlParameterSource()
                        .addValue("outboxId", outboxId)
                        .addValue("jobId", job.jobId())
                        .addValue("eventType", MessageTypes.PLACE_ATTEMPT)
                        .addValue("topic", TopicNames.clusterPlaceAttempt(cluster.region()))
                        .addValue("payload", jsonbMapper.toJsonb(envelope))
                        .addValue("status", OutboxStatus.PENDING.name())
                        .addValue("availableAt", timestamp(now))
                        .addValue("createdAt", timestamp(now))
        );
    }

    private ClusterCandidate clusterCandidate(ResultSet resultSet) throws SQLException {
        Instant lastCapacityReportAt = instant(resultSet.getTimestamp("last_capacity_report_at"));
        String capacitySnapshot = resultSet.getString("capacity_snapshot");
        return new ClusterCandidate(
                resultSet.getObject("id", UUID.class),
                resultSet.getString("name"),
                resultSet.getString("region"),
                ClusterStatus.valueOf(resultSet.getString("status")),
                capacityFresh(lastCapacityReportAt, capacitySnapshot),
                availableResources(resultSet, capacitySnapshot),
                ResourceProfile.of(
                        resultSet.getInt("worker_available_cpu"),
                        resultSet.getInt("worker_available_memory_mb"),
                        nullableInteger(resultSet, "worker_available_vram_mb")
                ),
                resultSet.getInt("queue_depth"),
                jsonbMapper.readStringMap(resultSet.getString("tags")),
                lastCapacityReportAt
        );
    }

    private Integer nullableInteger(ResultSet resultSet, String column) throws SQLException {
        Number value = (Number) resultSet.getObject(column);
        return value == null ? null : value.intValue();
    }

    private boolean capacityFresh(Instant lastCapacityReportAt, String capacitySnapshot) {
        if (lastCapacityReportAt == null || capacitySnapshot == null || capacitySnapshot.isBlank()) {
            return false;
        }
        Instant staleBefore = clock.instant().minusSeconds(properties.getClusterCapacityTtlSeconds());
        return !lastCapacityReportAt.isBefore(staleBefore);
    }

    private ResourceProfile availableResources(ResultSet resultSet, String capacitySnapshot) throws SQLException {
        if (capacitySnapshot == null || capacitySnapshot.isBlank()) {
            return new ResourceProfile(
                    resultSet.getObject("total_cpu", Integer.class),
                    resultSet.getObject("total_memory_mb", Integer.class),
                    resultSet.getObject("total_vram_mb", Integer.class)
            );
        }

        JsonNode snapshot = jsonbMapper.readTree(capacitySnapshot);
        return new ResourceProfile(
                integer(snapshot, "available_cpu"),
                integer(snapshot, "available_memory_mb"),
                integer(snapshot, "available_vram_mb")
        );
    }

    private RouteJobDetails loadRouteDetails(UUID jobId) {
        return jdbcTemplate.queryForObject(
                sqlLoader.load("scheduler/load-route-job-details.sql"),
                new MapSqlParameterSource("jobId", jobId),
                (resultSet, rowNumber) -> new RouteJobDetails(
                        resultSet.getString("image"),
                        resultSet.getString("command"),
                        jsonbMapper.readStringMap(resultSet.getString("environment")),
                        resultSet.getInt("timeout_seconds")
                )
        );
    }

    private int nextAttemptNumber(UUID jobId) {
        Integer value = jdbcTemplate.queryForObject(
                sqlLoader.load("scheduler/next-attempt-number.sql"),
                new MapSqlParameterSource("jobId", jobId),
                Integer.class
        );
        if (value == null || value < 1) {
            throw new IllegalStateException("Could not allocate an attempt number for job " + jobId + ".");
        }
        return value;
    }

    private Integer integer(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asInt();
    }

    private Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }

    private Timestamp timestamp(Instant instant) {
        return Timestamp.from(instant);
    }

    private record RouteJobDetails(
            String image,
            String command,
            Map<String, String> environment,
            int timeoutSeconds
    ) {
    }
}
