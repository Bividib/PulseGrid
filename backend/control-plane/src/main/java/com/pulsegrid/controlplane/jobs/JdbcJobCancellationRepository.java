package com.pulsegrid.controlplane.jobs;

import com.pulsegrid.common.domain.AttemptStatus;
import com.pulsegrid.common.domain.JobStatus;
import com.pulsegrid.common.domain.OutboxStatus;
import com.pulsegrid.common.events.EventEnvelope;
import com.pulsegrid.common.messaging.MessageTypes;
import com.pulsegrid.common.messaging.TopicNames;
import com.pulsegrid.common.messaging.commands.CancelClusterAttemptCommand;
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
import java.util.UUID;

@Repository
public class JdbcJobCancellationRepository implements JobCancellationRepository {
    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final JsonbMapper jsonbMapper;
    private final SqlLoader sqlLoader;
    private final Clock clock;

    public JdbcJobCancellationRepository(
            NamedParameterJdbcTemplate jdbcTemplate,
            JsonbMapper jsonbMapper,
            SqlLoader sqlLoader,
            Clock clock
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.jsonbMapper = jsonbMapper;
        this.sqlLoader = sqlLoader;
        this.clock = clock;
    }

    @Override
    @Transactional
    public JobCancellationResult cancel(UUID userId, UUID jobId, String reason) {
        List<CancellationState> states = jdbcTemplate.query(
                sqlLoader.load("jobs/cancellation/load-cancellation-state.sql"),
                new MapSqlParameterSource().addValue("jobId", jobId).addValue("userId", userId),
                (resultSet, rowNumber) -> state(resultSet)
        );
        if (states.isEmpty()) {
            return JobCancellationResult.of(JobCancellationStatus.NOT_FOUND, jobId, null, "Job was not found.");
        }

        CancellationState state = states.get(0);
        Instant now = clock.instant();
        if (state.jobStatus() == JobStatus.CANCELLED || state.jobStatus() == JobStatus.CANCEL_REQUESTED) {
            return JobCancellationResult.of(JobCancellationStatus.DUPLICATE, state.jobId(), state.attemptId(), "Cancellation was already requested.");
        }
        if (terminal(state.jobStatus())) {
            return JobCancellationResult.of(JobCancellationStatus.CONFLICT, state.jobId(), state.attemptId(), "Terminal job cannot be cancelled.");
        }
        if (state.attemptId() == null || state.attemptStatus() == null) {
            markJobCancelled(state.jobId(), reason, now);
            insertJobEvent(state.jobId(), null, "job.cancelled", Map.of("reason", reason), now);
            return JobCancellationResult.of(JobCancellationStatus.CANCELLED, state.jobId(), null, "Queued job cancelled.");
        }
        if (state.attemptStatus() == AttemptStatus.ROUTED_TO_CLUSTER || state.workerId() == null) {
            markAttemptCancelled(state.attemptId(), reason, now);
            markJobCancelled(state.jobId(), reason, now);
            insertJobEvent(state.jobId(), state.attemptId(), "job.cancelled", Map.of("reason", reason), now);
            return JobCancellationResult.of(JobCancellationStatus.CANCELLED, state.jobId(), state.attemptId(), "Unassigned job cancelled.");
        }
        if (!activeAttempt(state.attemptStatus()) || state.fencingToken() == null || state.assignmentGeneration() < 1) {
            return JobCancellationResult.of(JobCancellationStatus.CONFLICT, state.jobId(), state.attemptId(), "Current attempt cannot be cancelled.");
        }

        markJobCancelRequested(state.jobId(), state.attemptId(), now);
        insertJobEvent(state.jobId(), state.attemptId(), "job.cancel_requested", Map.of("reason", reason), now);
        insertClusterCancelOutbox(state, reason, now);
        return JobCancellationResult.of(JobCancellationStatus.REQUESTED, state.jobId(), state.attemptId(), "Cancellation requested.");
    }

    private CancellationState state(ResultSet resultSet) throws SQLException {
        String attemptStatus = resultSet.getString("attempt_status");
        return new CancellationState(
                resultSet.getObject("job_id", UUID.class),
                JobStatus.valueOf(resultSet.getString("job_status")),
                resultSet.getObject("attempt_id", UUID.class),
                resultSet.getInt("attempt_number"),
                attemptStatus == null ? null : AttemptStatus.valueOf(attemptStatus),
                resultSet.getString("region"),
                resultSet.getObject("worker_id", UUID.class),
                resultSet.getString("worker_name"),
                resultSet.getInt("assignment_generation"),
                resultSet.getString("fencing_token")
        );
    }

    private void markJobCancelled(UUID jobId, String reason, Instant now) {
        jdbcTemplate.update(
                sqlLoader.load("jobs/cancellation/mark-job-cancelled.sql"),
                new MapSqlParameterSource()
                        .addValue("jobId", jobId)
                        .addValue("status", JobStatus.CANCELLED.name())
                        .addValue("lastError", reason)
                        .addValue("finishedAt", timestamp(now))
                        .addValue("updatedAt", timestamp(now))
        );
    }

    private void markAttemptCancelled(UUID attemptId, String reason, Instant now) {
        jdbcTemplate.update(
                sqlLoader.load("jobs/cancellation/mark-attempt-cancelled.sql"),
                new MapSqlParameterSource()
                        .addValue("attemptId", attemptId)
                        .addValue("status", AttemptStatus.CANCELLED.name())
                        .addValue("failureReason", reason)
                        .addValue("finishedAt", timestamp(now))
                        .addValue("updatedAt", timestamp(now))
        );
    }

    private void markJobCancelRequested(UUID jobId, UUID attemptId, Instant now) {
        jdbcTemplate.update(
                sqlLoader.load("jobs/cancellation/mark-job-cancel-requested.sql"),
                new MapSqlParameterSource()
                        .addValue("jobId", jobId)
                        .addValue("attemptId", attemptId)
                        .addValue("status", JobStatus.CANCEL_REQUESTED.name())
                        .addValue("updatedAt", timestamp(now))
        );
    }

    private void insertJobEvent(UUID jobId, UUID attemptId, String eventType, Map<String, Object> payload, Instant now) {
        jdbcTemplate.update(
                sqlLoader.load("regional/lifecycle/insert-attempt-lifecycle-event.sql"),
                new MapSqlParameterSource()
                        .addValue("eventId", UUID.randomUUID())
                        .addValue("jobId", jobId)
                        .addValue("attemptId", attemptId)
                        .addValue("eventType", eventType)
                        .addValue("payload", jsonbMapper.toJsonb(payload))
                        .addValue("createdAt", timestamp(now))
        );
    }

    private void insertClusterCancelOutbox(CancellationState state, String reason, Instant now) {
        UUID outboxId = UUID.randomUUID();
        CancelClusterAttemptCommand command = new CancelClusterAttemptCommand(
                state.jobId(),
                state.attemptId(),
                state.attemptNumber(),
                state.region(),
                state.assignmentGeneration(),
                state.fencingToken(),
                reason,
                now
        );
        EventEnvelope<CancelClusterAttemptCommand> envelope = new EventEnvelope<>(
                outboxId,
                MessageTypes.CANCEL_CLUSTER_ATTEMPT,
                "v1",
                state.jobId(),
                now,
                command
        );
        jdbcTemplate.update(
                sqlLoader.load("jobs/cancellation/insert-cluster-cancel-outbox.sql"),
                new MapSqlParameterSource()
                        .addValue("outboxId", outboxId)
                        .addValue("jobId", state.jobId())
                        .addValue("eventType", MessageTypes.CANCEL_CLUSTER_ATTEMPT)
                        .addValue("topic", TopicNames.clusterCancelAttempt(state.region()))
                        .addValue("payload", jsonbMapper.toJsonb(envelope))
                        .addValue("status", OutboxStatus.PENDING.name())
                        .addValue("availableAt", timestamp(now))
                        .addValue("createdAt", timestamp(now))
        );
    }

    private boolean activeAttempt(AttemptStatus status) {
        return status == AttemptStatus.ASSIGNED || status == AttemptStatus.STARTING || status == AttemptStatus.RUNNING;
    }

    private boolean terminal(JobStatus status) {
        return status == JobStatus.SUCCEEDED
                || status == JobStatus.FAILED
                || status == JobStatus.TIMED_OUT
                || status == JobStatus.DEAD_LETTER;
    }

    private Timestamp timestamp(Instant instant) {
        return Timestamp.from(instant);
    }

    private record CancellationState(
            UUID jobId,
            JobStatus jobStatus,
            UUID attemptId,
            int attemptNumber,
            AttemptStatus attemptStatus,
            String region,
            UUID workerId,
            String workerName,
            int assignmentGeneration,
            String fencingToken
    ) {
    }
}
