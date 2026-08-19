package com.pulsegrid.controlplane.cluster.regional;

import com.pulsegrid.common.domain.AttemptStatus;
import com.pulsegrid.common.domain.JobStatus;
import com.pulsegrid.common.domain.OutboxStatus;
import com.pulsegrid.common.domain.WorkerStatus;
import com.pulsegrid.common.events.EventEnvelope;
import com.pulsegrid.common.messaging.MessageTypes;
import com.pulsegrid.common.messaging.TopicNames;
import com.pulsegrid.common.messaging.commands.RunAttemptCommand;
import com.pulsegrid.common.resources.ResourceProfile;
import com.pulsegrid.controlplane.cluster.placement.WorkerPlacementRequest;
import com.pulsegrid.controlplane.cluster.registry.WorkerSnapshot;
import com.pulsegrid.controlplane.persistence.JsonbMapper;
import com.pulsegrid.controlplane.persistence.SqlLoader;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcRegionalPlacementRepository implements RegionalPlacementRepository {

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final JsonbMapper jsonbMapper;
    private final SqlLoader sqlLoader;
    private final RegionalPlacementProperties properties;
    private final Clock clock;

    public JdbcRegionalPlacementRepository(
            NamedParameterJdbcTemplate jdbcTemplate,
            JsonbMapper jsonbMapper,
            SqlLoader sqlLoader,
            RegionalPlacementProperties properties,
            Clock clock
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.jsonbMapper = jsonbMapper;
        this.sqlLoader = sqlLoader;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    @Transactional
    public RegionalPlacementResult assign(WorkerPlacementRequest request, WorkerSnapshot worker) {
        Optional<PlacementState> maybeState = loadPlacementState(request, worker);
        if (maybeState.isEmpty()) {
            return skipped(RegionalPlacementStatus.STALE_COMMAND, request, worker, "Attempt or worker no longer exists.");
        }
        PlacementState state = maybeState.get();
        Optional<RegionalPlacementResult> invalid = validateState(request, worker, state);
        if (invalid.isPresent()) {
            return invalid.get();
        }

        WorkerReservations reservations = loadWorkerReservations(worker.workerId());
        ResourceProfile durableAvailable = ResourceProfile.of(
                state.workerTotalCpu() - reservations.cpuReserved(),
                state.workerTotalMemoryMb() - reservations.memoryMbReserved(),
                state.workerTotalVramMb() == null ? null : state.workerTotalVramMb() - reservations.vramMbReserved()
        );
        if (!durableAvailable.fits(request.resources())) {
            return skipped(
                    RegionalPlacementStatus.INSUFFICIENT_CAPACITY,
                    request,
                    worker,
                    "Worker no longer has enough durable unreserved capacity."
            );
        }

        UUID allocationId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        UUID outboxId = UUID.randomUUID();
        Instant now = clock.instant();
        Instant leaseExpiresAt = now.plus(properties.getAssignmentLeaseDuration());
        int assignmentGeneration = state.assignmentGeneration() + 1;
        String fencingToken = UUID.randomUUID().toString();

        int assigned = assignAttempt(request, worker, assignmentGeneration, fencingToken, leaseExpiresAt, now);
        if (assigned != 1) {
            return skipped(
                    RegionalPlacementStatus.STALE_COMMAND,
                    request,
                    worker,
                    "Attempt changed before assignment could be persisted."
            );
        }
        insertAllocation(request, allocationId, now);
        int scheduled = scheduleJob(request, now);
        if (scheduled != 1) {
            throw new IllegalStateException("Assigned attempt " + request.attemptId() + " but failed to schedule job.");
        }
        insertAssignedEvent(request, worker, eventId, assignmentGeneration, fencingToken, now);
        insertRunAttemptOutbox(request, worker, outboxId, assignmentGeneration, fencingToken, now);
        return RegionalPlacementResult.assigned(request.jobId(), request.attemptId(), worker.workerId());
    }

    private Optional<RegionalPlacementResult> validateState(
            WorkerPlacementRequest request,
            WorkerSnapshot worker,
            PlacementState state
    ) {
        if (state.attemptStatus() == AttemptStatus.ASSIGNED
                && state.jobStatus() == JobStatus.SCHEDULED
                && Objects.equals(state.workerId(), worker.workerId())) {
            return Optional.of(skipped(RegionalPlacementStatus.ALREADY_ASSIGNED, request, worker, "Attempt is already assigned."));
        }
        if (!Objects.equals(state.jobId(), request.jobId())
                || !Objects.equals(state.currentAttemptId(), request.attemptId())
                || !Objects.equals(state.clusterId(), request.clusterId())
                || state.attemptNumber() != request.attemptNumber()
                || state.jobStatus() != JobStatus.ROUTED
                || state.attemptStatus() != AttemptStatus.ROUTED_TO_CLUSTER
                || state.workerId() != null) {
            return Optional.of(skipped(
                    RegionalPlacementStatus.STALE_COMMAND,
                    request,
                    worker,
                    "Placement command no longer matches the current routed attempt."
            ));
        }
        if (!Objects.equals(state.workerClusterId(), request.clusterId())
                || !state.workerStatus().isSchedulable()
                || !state.workerRoutingEnabled()) {
            return Optional.of(skipped(
                    RegionalPlacementStatus.WORKER_NOT_AVAILABLE,
                    request,
                    worker,
                    "Chosen worker is no longer durably available."
            ));
        }
        return Optional.empty();
    }

    private Optional<PlacementState> loadPlacementState(WorkerPlacementRequest request, WorkerSnapshot worker) {
        List<PlacementState> states = jdbcTemplate.query(
                sqlLoader.load("regional/load-placement-state.sql"),
                new MapSqlParameterSource()
                        .addValue("attemptId", request.attemptId())
                        .addValue("workerId", worker.workerId()),
                (resultSet, rowNumber) -> placementState(resultSet)
        );
        return states.stream().findFirst();
    }

    private PlacementState placementState(ResultSet resultSet) throws SQLException {
        return new PlacementState(
                resultSet.getObject("job_id", UUID.class),
                JobStatus.valueOf(resultSet.getString("job_status")),
                resultSet.getObject("current_attempt_id", UUID.class),
                resultSet.getObject("attempt_id", UUID.class),
                resultSet.getInt("attempt_number"),
                AttemptStatus.valueOf(resultSet.getString("attempt_status")),
                resultSet.getObject("cluster_id", UUID.class),
                resultSet.getObject("attempt_worker_id", UUID.class),
                resultSet.getInt("assignment_generation"),
                resultSet.getObject("worker_cluster_id", UUID.class),
                WorkerStatus.valueOf(resultSet.getString("worker_status")),
                resultSet.getBoolean("worker_routing_enabled"),
                resultSet.getInt("worker_total_cpu"),
                resultSet.getInt("worker_total_memory_mb"),
                resultSet.getObject("worker_total_vram_mb", Integer.class)
        );
    }

    private WorkerReservations loadWorkerReservations(UUID workerId) {
        return jdbcTemplate.queryForObject(
                sqlLoader.load("regional/load-worker-reservations.sql"),
                new MapSqlParameterSource("workerId", workerId),
                (resultSet, rowNumber) -> new WorkerReservations(
                        resultSet.getInt("cpu_reserved"),
                        resultSet.getInt("memory_mb_reserved"),
                        resultSet.getInt("vram_mb_reserved")
                )
        );
    }

    private void insertAllocation(WorkerPlacementRequest request, UUID allocationId, Instant now) {
        jdbcTemplate.update(
                sqlLoader.load("regional/insert-resource-allocation.sql"),
                new MapSqlParameterSource()
                        .addValue("allocationId", allocationId)
                        .addValue("attemptId", request.attemptId())
                        .addValue("cpuReserved", request.resources().cpu())
                        .addValue("memoryMbReserved", request.resources().memoryMb())
                        .addValue("vramMbReserved", request.resources().vramMb())
                        .addValue("createdAt", timestamp(now))
        );
    }

    private int assignAttempt(
            WorkerPlacementRequest request,
            WorkerSnapshot worker,
            int assignmentGeneration,
            String fencingToken,
            Instant leaseExpiresAt,
            Instant now
    ) {
        return jdbcTemplate.update(
                sqlLoader.load("regional/assign-attempt.sql"),
                new MapSqlParameterSource()
                        .addValue("status", AttemptStatus.ASSIGNED.name())
                        .addValue("workerId", worker.workerId())
                        .addValue("assignmentGeneration", assignmentGeneration)
                        .addValue("fencingToken", fencingToken)
                        .addValue("leaseExpiresAt", timestamp(leaseExpiresAt))
                        .addValue("updatedAt", timestamp(now))
                        .addValue("attemptId", request.attemptId())
        );
    }

    private int scheduleJob(WorkerPlacementRequest request, Instant now) {
        return jdbcTemplate.update(
                sqlLoader.load("regional/schedule-job.sql"),
                new MapSqlParameterSource()
                        .addValue("status", JobStatus.SCHEDULED.name())
                        .addValue("updatedAt", timestamp(now))
                        .addValue("jobId", request.jobId())
                        .addValue("attemptId", request.attemptId())
        );
    }

    private void insertAssignedEvent(
            WorkerPlacementRequest request,
            WorkerSnapshot worker,
            UUID eventId,
            int assignmentGeneration,
            String fencingToken,
            Instant now
    ) {
        jdbcTemplate.update(
                sqlLoader.load("regional/insert-attempt-assigned-event.sql"),
                new MapSqlParameterSource()
                        .addValue("eventId", eventId)
                        .addValue("jobId", request.jobId())
                        .addValue("attemptId", request.attemptId())
                        .addValue("eventType", "attempt.assigned")
                        .addValue("payload", jsonbMapper.toJsonb(Map.of(
                                "workerId", worker.workerId(),
                                "workerName", worker.workerName(),
                                "assignmentGeneration", assignmentGeneration,
                                "fencingToken", fencingToken
                        )))
                        .addValue("createdAt", timestamp(now))
        );
    }

    private void insertRunAttemptOutbox(
            WorkerPlacementRequest request,
            WorkerSnapshot worker,
            UUID outboxId,
            int assignmentGeneration,
            String fencingToken,
            Instant now
    ) {
        RunAttemptCommand command = new RunAttemptCommand(
                request.jobId(),
                request.attemptId(),
                request.attemptNumber(),
                worker.workerId(),
                worker.workerName(),
                request.region(),
                assignmentGeneration,
                fencingToken,
                request.image(),
                request.command(),
                request.environment(),
                request.resources().cpu(),
                request.resources().memoryMb(),
                request.resources().vramMb(),
                request.timeoutSeconds()
        );
        EventEnvelope<RunAttemptCommand> envelope = new EventEnvelope<>(
                outboxId,
                MessageTypes.RUN_ATTEMPT,
                "v1",
                request.jobId(),
                now,
                command
        );

        jdbcTemplate.update(
                sqlLoader.load("regional/insert-run-attempt-outbox.sql"),
                new MapSqlParameterSource()
                        .addValue("outboxId", outboxId)
                        .addValue("attemptId", request.attemptId())
                        .addValue("eventType", MessageTypes.RUN_ATTEMPT)
                        .addValue("topic", TopicNames.workerRunAttempt(request.region(), worker.workerName()))
                        .addValue("payload", jsonbMapper.toJsonb(envelope))
                        .addValue("status", OutboxStatus.PENDING.name())
                        .addValue("availableAt", timestamp(now))
                        .addValue("createdAt", timestamp(now))
        );
    }

    private RegionalPlacementResult skipped(
            RegionalPlacementStatus status,
            WorkerPlacementRequest request,
            WorkerSnapshot worker,
            String message
    ) {
        return RegionalPlacementResult.skipped(status, request.jobId(), request.attemptId(), worker.workerId(), message);
    }

    private Timestamp timestamp(Instant instant) {
        return Timestamp.from(instant);
    }

    private record PlacementState(
            UUID jobId,
            JobStatus jobStatus,
            UUID currentAttemptId,
            UUID attemptId,
            int attemptNumber,
            AttemptStatus attemptStatus,
            UUID clusterId,
            UUID workerId,
            int assignmentGeneration,
            UUID workerClusterId,
            WorkerStatus workerStatus,
            boolean workerRoutingEnabled,
            int workerTotalCpu,
            int workerTotalMemoryMb,
            Integer workerTotalVramMb
    ) {
    }

    private record WorkerReservations(
            int cpuReserved,
            int memoryMbReserved,
            int vramMbReserved
    ) {
    }
}
