package com.pulsegrid.controlplane.cluster.regional;

import com.pulsegrid.common.domain.AttemptStatus;
import com.pulsegrid.common.domain.JobStatus;
import com.pulsegrid.common.domain.OutboxStatus;
import com.pulsegrid.common.events.EventEnvelope;
import com.pulsegrid.common.messaging.MessageTypes;
import com.pulsegrid.common.messaging.TopicNames;
import com.pulsegrid.common.messaging.commands.CancelClusterAttemptCommand;
import com.pulsegrid.common.messaging.commands.CancelWorkerAttemptCommand;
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
import java.util.Objects;
import java.util.UUID;

@Repository
public class JdbcRegionalCancellationRepository implements RegionalCancellationRepository {
    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final JsonbMapper jsonbMapper;
    private final SqlLoader sqlLoader;
    private final Clock clock;

    public JdbcRegionalCancellationRepository(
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
    public RegionalCancellationResult dispatch(CancelClusterAttemptCommand command) {
        List<CancellationState> states = jdbcTemplate.query(
                sqlLoader.load("regional/cancellation/load-cancellation-state.sql"),
                new MapSqlParameterSource("attemptId", command.attemptId()),
                (resultSet, rowNumber) -> state(resultSet)
        );
        if (states.isEmpty()) {
            return skipped(RegionalCancellationStatus.STALE, command, null, "Attempt no longer exists.");
        }

        CancellationState state = states.get(0);
        if (state.attemptStatus() == AttemptStatus.CANCELLED && state.jobStatus() == JobStatus.CANCELLED) {
            return skipped(RegionalCancellationStatus.DUPLICATE, command, state, "Attempt cancellation was already recorded.");
        }
        if (terminal(state.jobStatus()) || terminal(state.attemptStatus())) {
            return skipped(RegionalCancellationStatus.CONFLICT, command, state, "Attempt is already terminal.");
        }
        if (!matches(command, state)) {
            return skipped(RegionalCancellationStatus.STALE, command, state, "Cancel command does not match the current assignment.");
        }

        Instant now = clock.instant();
        UUID outboxId = UUID.randomUUID();
        CancelWorkerAttemptCommand workerCommand = new CancelWorkerAttemptCommand(
                command.jobId(),
                command.attemptId(),
                command.attemptNumber(),
                state.workerId(),
                state.workerName(),
                command.region(),
                command.assignmentGeneration(),
                command.fencingToken(),
                command.reason(),
                now
        );
        EventEnvelope<CancelWorkerAttemptCommand> envelope = new EventEnvelope<>(
                outboxId,
                MessageTypes.CANCEL_WORKER_ATTEMPT,
                "v1",
                command.jobId(),
                now,
                workerCommand
        );
        jdbcTemplate.update(
                sqlLoader.load("regional/cancellation/insert-worker-cancel-outbox.sql"),
                new MapSqlParameterSource()
                        .addValue("outboxId", outboxId)
                        .addValue("attemptId", command.attemptId())
                        .addValue("eventType", MessageTypes.CANCEL_WORKER_ATTEMPT)
                        .addValue("topic", TopicNames.workerCancelAttempt(command.region(), state.workerName()))
                        .addValue("payload", jsonbMapper.toJsonb(envelope))
                        .addValue("status", OutboxStatus.PENDING.name())
                        .addValue("availableAt", timestamp(now))
                        .addValue("createdAt", timestamp(now))
        );
        return RegionalCancellationResult.dispatched(command.jobId(), command.attemptId(), state.workerId());
    }

    private CancellationState state(ResultSet resultSet) throws SQLException {
        return new CancellationState(
                resultSet.getObject("job_id", UUID.class),
                JobStatus.valueOf(resultSet.getString("job_status")),
                resultSet.getObject("current_attempt_id", UUID.class),
                resultSet.getObject("attempt_id", UUID.class),
                resultSet.getInt("attempt_number"),
                AttemptStatus.valueOf(resultSet.getString("attempt_status")),
                resultSet.getString("region"),
                resultSet.getObject("worker_id", UUID.class),
                resultSet.getString("worker_name"),
                resultSet.getInt("assignment_generation"),
                resultSet.getString("fencing_token")
        );
    }

    private boolean matches(CancelClusterAttemptCommand command, CancellationState state) {
        return Objects.equals(state.jobId(), command.jobId())
                && Objects.equals(state.currentAttemptId(), command.attemptId())
                && Objects.equals(state.attemptId(), command.attemptId())
                && state.attemptNumber() == command.attemptNumber()
                && state.jobStatus() == JobStatus.CANCEL_REQUESTED
                && active(state.attemptStatus())
                && Objects.equals(state.region(), command.region())
                && state.workerId() != null
                && state.workerName() != null
                && state.assignmentGeneration() == command.assignmentGeneration()
                && Objects.equals(state.fencingToken(), command.fencingToken());
    }

    private boolean active(AttemptStatus status) {
        return status == AttemptStatus.ASSIGNED
                || status == AttemptStatus.STARTING
                || status == AttemptStatus.RUNNING;
    }

    private boolean terminal(JobStatus status) {
        return status == JobStatus.SUCCEEDED
                || status == JobStatus.FAILED
                || status == JobStatus.TIMED_OUT
                || status == JobStatus.CANCELLED
                || status == JobStatus.DEAD_LETTER;
    }

    private boolean terminal(AttemptStatus status) {
        return status == AttemptStatus.SUCCEEDED
                || status == AttemptStatus.FAILED
                || status == AttemptStatus.TIMED_OUT
                || status == AttemptStatus.CANCELLED
                || status == AttemptStatus.LOST;
    }

    private RegionalCancellationResult skipped(
            RegionalCancellationStatus status,
            CancelClusterAttemptCommand command,
            CancellationState state,
            String message
    ) {
        return RegionalCancellationResult.skipped(
                status,
                command.jobId(),
                command.attemptId(),
                state == null ? null : state.workerId(),
                message
        );
    }

    private Timestamp timestamp(Instant instant) {
        return Timestamp.from(instant);
    }

    private record CancellationState(
            UUID jobId,
            JobStatus jobStatus,
            UUID currentAttemptId,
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
