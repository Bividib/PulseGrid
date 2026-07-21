package com.pulsegrid.controlplane.cluster.regional;

import com.pulsegrid.common.domain.AttemptStatus;
import com.pulsegrid.common.domain.JobStatus;
import com.pulsegrid.common.events.AttemptCancelledEvent;
import com.pulsegrid.common.events.AttemptCompletedEvent;
import com.pulsegrid.common.events.AttemptFailedEvent;
import com.pulsegrid.common.events.AttemptStartedEvent;
import com.pulsegrid.common.events.EventEnvelope;
import com.pulsegrid.common.messaging.MessageTypes;
import com.pulsegrid.common.messaging.TopicNames;
import com.pulsegrid.controlplane.cluster.recovery.RetryBackoffPolicy;
import com.pulsegrid.controlplane.persistence.JsonbMapper;
import com.pulsegrid.controlplane.persistence.SqlLoader;
import com.pulsegrid.controlplane.observability.PulseGridTransitionMetrics;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcAttemptLifecycleRepository implements AttemptLifecycleRepository {
    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final JsonbMapper jsonbMapper;
    private final SqlLoader sqlLoader;
    private final RetryBackoffPolicy retryBackoffPolicy;
    private final PulseGridTransitionMetrics metrics;

    public JdbcAttemptLifecycleRepository(
            NamedParameterJdbcTemplate jdbcTemplate,
            JsonbMapper jsonbMapper,
            SqlLoader sqlLoader,
            RetryBackoffPolicy retryBackoffPolicy,
            PulseGridTransitionMetrics metrics
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.jsonbMapper = jsonbMapper;
        this.sqlLoader = sqlLoader;
        this.retryBackoffPolicy = retryBackoffPolicy;
        this.metrics = metrics;
    }

    @Override
    @Transactional
    public AttemptLifecycleResult recordStarted(AttemptStartedEvent event) {
        Optional<LifecycleState> maybeState = loadState(event.attemptId());
        if (maybeState.isEmpty()) {
            return AttemptLifecycleResult.stale(event.jobId(), event.attemptId(), "Attempt no longer exists.");
        }
        LifecycleState state = maybeState.get();
        if (state.attemptStatus() == AttemptStatus.RUNNING && state.jobStatus() == JobStatus.RUNNING) {
            return AttemptLifecycleResult.duplicate(event.jobId(), event.attemptId(), "Attempt start was already recorded.");
        }
        if (!matches(event, state) || state.attemptStatus() != AttemptStatus.ASSIGNED || state.jobStatus() != JobStatus.SCHEDULED) {
            return AttemptLifecycleResult.stale(event.jobId(), event.attemptId(), "Started event does not match the current assignment.");
        }

        int attemptUpdated = jdbcTemplate.update(
                sqlLoader.load("regional/lifecycle/mark-attempt-running.sql"),
                new MapSqlParameterSource()
                        .addValue("status", AttemptStatus.RUNNING.name())
                        .addValue("containerId", event.executionId())
                        .addValue("stdoutPath", event.stdoutPath())
                        .addValue("stderrPath", event.stderrPath())
                        .addValue("artifactDir", event.artifactDir())
                        .addValue("startedAt", timestamp(event.startedAt()))
                        .addValue("updatedAt", timestamp(event.startedAt()))
                        .addValue("attemptId", event.attemptId())
        );
        int jobUpdated = jdbcTemplate.update(
                sqlLoader.load("regional/lifecycle/mark-job-running.sql"),
                new MapSqlParameterSource()
                        .addValue("status", JobStatus.RUNNING.name())
                        .addValue("startedAt", timestamp(event.startedAt()))
                        .addValue("updatedAt", timestamp(event.startedAt()))
                        .addValue("jobId", event.jobId())
                        .addValue("attemptId", event.attemptId())
        );
        if (attemptUpdated != 1 || jobUpdated != 1) {
            throw new IllegalStateException("Failed to persist started lifecycle for attempt " + event.attemptId() + ".");
        }
        insertEvent(event.jobId(), event.attemptId(), "attempt.started", Map.of(
                "workerId", event.workerId(),
                "workerName", event.workerName(),
                "executionId", event.executionId(),
                "assignmentGeneration", event.assignmentGeneration()
        ), event.startedAt());
        return AttemptLifecycleResult.recorded(event.jobId(), event.attemptId(), "Attempt marked running.");
    }

    @Override
    @Transactional
    public AttemptLifecycleResult recordCompleted(AttemptCompletedEvent event) {
        Optional<LifecycleState> maybeState = loadState(event.attemptId());
        if (maybeState.isEmpty()) {
            return AttemptLifecycleResult.stale(event.jobId(), event.attemptId(), "Attempt no longer exists.");
        }
        LifecycleState state = maybeState.get();
        if (state.attemptStatus() == AttemptStatus.SUCCEEDED && state.jobStatus() == JobStatus.SUCCEEDED) {
            return AttemptLifecycleResult.duplicate(event.jobId(), event.attemptId(), "Attempt completion was already recorded.");
        }
        if (!matches(event, state) || !activeForTerminal(state)) {
            return AttemptLifecycleResult.stale(event.jobId(), event.attemptId(), "Completed event does not match the current assignment.");
        }

        markTerminalAttempt(event, AttemptStatus.SUCCEEDED, null, event.exitCode(), event.finishedAt());
        markTerminalJob(event.jobId(), event.attemptId(), JobStatus.SUCCEEDED, null, event.finishedAt());
        releaseAllocation(event.attemptId(), event.finishedAt());
        insertEvent(event.jobId(), event.attemptId(), "attempt.completed", Map.of(
                "workerId", event.workerId(),
                "workerName", event.workerName(),
                "exitCode", event.exitCode()
        ), event.finishedAt());
        return AttemptLifecycleResult.recorded(event.jobId(), event.attemptId(), "Attempt marked succeeded.");
    }

    @Override
    @Transactional
    public AttemptLifecycleResult recordFailed(AttemptFailedEvent event) {
        Optional<LifecycleState> maybeState = loadState(event.attemptId());
        if (maybeState.isEmpty()) {
            return AttemptLifecycleResult.stale(event.jobId(), event.attemptId(), "Attempt no longer exists.");
        }
        LifecycleState state = maybeState.get();
        if (terminal(state.attemptStatus())) {
            return AttemptLifecycleResult.duplicate(event.jobId(), event.attemptId(), "Attempt failure was already recorded.");
        }
        if (!matches(event, state) || !activeForTerminal(state)) {
            return AttemptLifecycleResult.stale(event.jobId(), event.attemptId(), "Failed event does not match the current assignment.");
        }

        AttemptStatus terminalStatus = timedOut(event) ? AttemptStatus.TIMED_OUT : AttemptStatus.FAILED;
        markTerminalAttempt(event, terminalStatus, event.failureReason(), event.exitCode(), event.finishedAt());
        releaseAllocation(event.attemptId(), event.finishedAt());
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("workerId", event.workerId());
        payload.put("workerName", event.workerName());
        payload.put("exitCode", event.exitCode());
        payload.put("failureReason", event.failureReason());
        insertEvent(event.jobId(), event.attemptId(), eventType(terminalStatus), payload, event.finishedAt());
        FailureOutcome outcome = applyFailureOutcome(state, terminalStatus, event.failureReason(), event.finishedAt());
        return AttemptLifecycleResult.recorded(event.jobId(), event.attemptId(), outcome.message());
    }

    @Override
    @Transactional
    public AttemptLifecycleResult recordCancelled(AttemptCancelledEvent event) {
        Optional<LifecycleState> maybeState = loadState(event.attemptId());
        if (maybeState.isEmpty()) {
            return AttemptLifecycleResult.stale(event.jobId(), event.attemptId(), "Attempt no longer exists.");
        }
        LifecycleState state = maybeState.get();
        if (state.attemptStatus() == AttemptStatus.CANCELLED && state.jobStatus() == JobStatus.CANCELLED) {
            return AttemptLifecycleResult.duplicate(event.jobId(), event.attemptId(), "Attempt cancellation was already recorded.");
        }
        if (!matches(event, state) || !cancellableForTerminal(state)) {
            return AttemptLifecycleResult.stale(event.jobId(), event.attemptId(), "Cancelled event does not match the current assignment.");
        }

        markCancelledAttempt(event);
        markTerminalJob(event.jobId(), event.attemptId(), JobStatus.CANCELLED, event.reason(), event.cancelledAt());
        releaseAllocation(event.attemptId(), event.cancelledAt());
        insertEvent(event.jobId(), event.attemptId(), "attempt.cancelled", Map.of(
                "workerId", event.workerId(),
                "workerName", event.workerName(),
                "reason", event.reason()
        ), event.cancelledAt());
        return AttemptLifecycleResult.recorded(event.jobId(), event.attemptId(), "Attempt marked cancelled.");
    }

    @Override
    @Transactional
    public AttemptLifecycleResult recordLost(UUID attemptId, Instant lostAt, String reason) {
        Optional<LifecycleState> maybeState = loadState(attemptId);
        if (maybeState.isEmpty()) {
            return AttemptLifecycleResult.stale(null, attemptId, "Attempt no longer exists.");
        }
        LifecycleState state = maybeState.get();
        if (terminal(state.attemptStatus())) {
            return AttemptLifecycleResult.duplicate(state.jobId(), attemptId, "Attempt is already terminal.");
        }
        if (!activeForTerminal(state)) {
            return AttemptLifecycleResult.stale(state.jobId(), attemptId, "Attempt is not an active current assignment.");
        }

        markTerminalAttempt(attemptId, AttemptStatus.LOST, reason, null, null, null, null, lostAt);
        releaseAllocation(attemptId, lostAt);
        insertEvent(state.jobId(), attemptId, "attempt.lost", Map.of("reason", reason), lostAt);
        FailureOutcome outcome = applyFailureOutcome(state, AttemptStatus.LOST, reason, lostAt);
        return AttemptLifecycleResult.recorded(state.jobId(), attemptId, outcome.message());
    }

    @Override
    @Transactional
    public AttemptLifecycleResult recordPlacementRejected(UUID attemptId, Instant rejectedAt, String reason) {
        Optional<LifecycleState> maybeState = loadState(attemptId);
        if (maybeState.isEmpty()) {
            return AttemptLifecycleResult.stale(null, attemptId, "Attempt no longer exists.");
        }
        LifecycleState state = maybeState.get();
        if (terminal(state.attemptStatus())) {
            return AttemptLifecycleResult.duplicate(state.jobId(), attemptId, "Attempt is already terminal.");
        }
        if (state.jobStatus() != JobStatus.ROUTED || state.attemptStatus() != AttemptStatus.ROUTED_TO_CLUSTER) {
            return AttemptLifecycleResult.stale(state.jobId(), attemptId, "Attempt is not a routed placement candidate.");
        }

        markTerminalAttempt(attemptId, AttemptStatus.FAILED, reason, null, null, null, null, rejectedAt);
        insertEvent(state.jobId(), attemptId, "attempt.placement_rejected", Map.of("reason", reason), rejectedAt);
        FailureOutcome outcome = applyFailureOutcome(state, AttemptStatus.FAILED, reason, rejectedAt);
        return AttemptLifecycleResult.recorded(state.jobId(), attemptId, outcome.message());
    }

    private Optional<LifecycleState> loadState(UUID attemptId) {
        List<LifecycleState> states = jdbcTemplate.query(
                sqlLoader.load("regional/lifecycle/load-attempt-lifecycle-state.sql"),
                new MapSqlParameterSource("attemptId", attemptId),
                (resultSet, rowNumber) -> lifecycleState(resultSet)
        );
        return states.stream().findFirst();
    }

    private LifecycleState lifecycleState(ResultSet resultSet) throws SQLException {
        return new LifecycleState(
                resultSet.getObject("job_id", UUID.class),
                JobStatus.valueOf(resultSet.getString("job_status")),
                resultSet.getObject("current_attempt_id", UUID.class),
                resultSet.getObject("attempt_id", UUID.class),
                resultSet.getInt("attempt_number"),
                AttemptStatus.valueOf(resultSet.getString("attempt_status")),
                resultSet.getObject("worker_id", UUID.class),
                resultSet.getInt("assignment_generation"),
                resultSet.getString("fencing_token")
                ,
                resultSet.getInt("retry_count"),
                resultSet.getInt("max_retries")
        );
    }

    private boolean matches(AttemptStartedEvent event, LifecycleState state) {
        return matchesIdentity(
                event.jobId(),
                event.attemptId(),
                event.attemptNumber(),
                event.workerId(),
                event.assignmentGeneration(),
                event.fencingToken(),
                state
        );
    }

    private boolean matches(AttemptCompletedEvent event, LifecycleState state) {
        return matchesIdentity(
                event.jobId(),
                event.attemptId(),
                event.attemptNumber(),
                event.workerId(),
                event.assignmentGeneration(),
                event.fencingToken(),
                state
        );
    }

    private boolean matches(AttemptFailedEvent event, LifecycleState state) {
        return matchesIdentity(
                event.jobId(),
                event.attemptId(),
                event.attemptNumber(),
                event.workerId(),
                event.assignmentGeneration(),
                event.fencingToken(),
                state
        );
    }

    private boolean matches(AttemptCancelledEvent event, LifecycleState state) {
        return matchesIdentity(
                event.jobId(),
                event.attemptId(),
                event.attemptNumber(),
                event.workerId(),
                event.assignmentGeneration(),
                event.fencingToken(),
                state
        );
    }

    private boolean matchesIdentity(
            UUID jobId,
            UUID attemptId,
            int attemptNumber,
            UUID workerId,
            int assignmentGeneration,
            String fencingToken,
            LifecycleState state
    ) {
        return Objects.equals(state.jobId(), jobId)
                && Objects.equals(state.currentAttemptId(), attemptId)
                && Objects.equals(state.attemptId(), attemptId)
                && state.attemptNumber() == attemptNumber
                && Objects.equals(state.workerId(), workerId)
                && state.assignmentGeneration() == assignmentGeneration
                && Objects.equals(state.fencingToken(), fencingToken);
    }

    private boolean activeForTerminal(LifecycleState state) {
        boolean activeJob = state.jobStatus() == JobStatus.SCHEDULED
                || state.jobStatus() == JobStatus.STARTING
                || state.jobStatus() == JobStatus.RUNNING
                || state.jobStatus() == JobStatus.CANCEL_REQUESTED;
        boolean activeAttempt = state.attemptStatus() == AttemptStatus.ASSIGNED
                || state.attemptStatus() == AttemptStatus.RUNNING
                || state.attemptStatus() == AttemptStatus.STARTING;
        return activeJob && activeAttempt;
    }

    private boolean cancellableForTerminal(LifecycleState state) {
        boolean activeJob = state.jobStatus() == JobStatus.SCHEDULED
                || state.jobStatus() == JobStatus.STARTING
                || state.jobStatus() == JobStatus.RUNNING
                || state.jobStatus() == JobStatus.CANCEL_REQUESTED;
        boolean activeAttempt = state.attemptStatus() == AttemptStatus.ASSIGNED
                || state.attemptStatus() == AttemptStatus.RUNNING
                || state.attemptStatus() == AttemptStatus.STARTING;
        return activeJob && activeAttempt;
    }

    private boolean timedOut(AttemptFailedEvent event) {
        return Integer.valueOf(124).equals(event.exitCode())
                || event.failureReason().toLowerCase().contains("timeout")
                || event.failureReason().toLowerCase().contains("exceeded timeout");
    }

    private String eventType(AttemptStatus terminalStatus) {
        return terminalStatus == AttemptStatus.TIMED_OUT ? "attempt.timed_out" : "attempt.failed";
    }

    private boolean terminal(AttemptStatus status) {
        return status == AttemptStatus.SUCCEEDED
                || status == AttemptStatus.FAILED
                || status == AttemptStatus.TIMED_OUT
                || status == AttemptStatus.CANCELLED
                || status == AttemptStatus.LOST;
    }

    private FailureOutcome applyFailureOutcome(
            LifecycleState state,
            AttemptStatus attemptStatus,
            String reason,
            Instant failedAt
    ) {
        // PostgreSQL stores timestamptz at microsecond precision. Keep the
        // job-level consequence strictly after the attempt event so API order
        // remains causal instead of falling back to random UUID ordering.
        Instant followUpAt = failedAt.plusNanos(1_000);
        int nextRetryCount = state.retryCount() + 1;
        if (state.retryCount() < state.maxRetries()) {
            Instant nextRetryAt = failedAt.plus(retryBackoffPolicy.delayForRetry(nextRetryCount));
            markJobRetrying(state.jobId(), state.attemptId(), reason, nextRetryCount, nextRetryAt, failedAt);
            insertEvent(state.jobId(), state.attemptId(), "job.retrying", Map.of(
                    "reason", reason,
                    "attemptStatus", attemptStatus.name(),
                    "retryCount", nextRetryCount,
                    "nextRetryAt", nextRetryAt.toString()
            ), followUpAt);
            insertLifecycleOutbox(state.jobId(), state.attemptId(), MessageTypes.JOB_RETRYING, TopicNames.JOB_RETRYING, Map.of(
                    "jobId", state.jobId(),
                    "attemptId", state.attemptId(),
                    "attemptStatus", attemptStatus.name(),
                    "reason", reason,
                    "retryCount", nextRetryCount,
                    "nextRetryAt", nextRetryAt.toString()
            ), followUpAt);
            metrics.retryScheduled();
            return new FailureOutcome("Attempt marked " + attemptStatus + "; job scheduled for retry " + nextRetryCount + ".");
        }

        JobStatus finalStatus = attemptStatus == AttemptStatus.TIMED_OUT ? JobStatus.TIMED_OUT : JobStatus.DEAD_LETTER;
        markTerminalJob(state.jobId(), state.attemptId(), finalStatus, reason, failedAt);
        insertEvent(state.jobId(), state.attemptId(), "job.dead_lettered", Map.of(
                "reason", reason,
                "attemptStatus", attemptStatus.name(),
                "retryCount", state.retryCount(),
                "maxRetries", state.maxRetries()
        ), followUpAt);
        insertLifecycleOutbox(state.jobId(), state.attemptId(), MessageTypes.JOB_DEAD_LETTERED, TopicNames.JOB_DEAD_LETTERED, Map.of(
                "jobId", state.jobId(),
                "attemptId", state.attemptId(),
                "attemptStatus", attemptStatus.name(),
                "reason", reason,
                "retryCount", state.retryCount(),
                "maxRetries", state.maxRetries()
        ), followUpAt);
        metrics.retryExhausted();
        return new FailureOutcome("Attempt marked " + attemptStatus + "; job moved to " + finalStatus + ".");
    }

    private void markJobRetrying(
            UUID jobId,
            UUID attemptId,
            String reason,
            int retryCount,
            Instant nextRetryAt,
            Instant updatedAt
    ) {
        int updated = jdbcTemplate.update(
                sqlLoader.load("regional/lifecycle/mark-job-retrying.sql"),
                new MapSqlParameterSource()
                        .addValue("status", JobStatus.RETRYING.name())
                        .addValue("retryCount", retryCount)
                        .addValue("nextRetryAt", timestamp(nextRetryAt))
                        .addValue("lastError", reason)
                        .addValue("updatedAt", timestamp(updatedAt))
                        .addValue("jobId", jobId)
                        .addValue("attemptId", attemptId)
        );
        if (updated != 1) {
            throw new IllegalStateException("Failed to mark job " + jobId + " retrying.");
        }
    }

    private void insertLifecycleOutbox(
            UUID jobId,
            UUID attemptId,
            String messageType,
            String topic,
            Map<String, Object> payload,
            Instant now
    ) {
        UUID outboxId = UUID.randomUUID();
        EventEnvelope<Map<String, Object>> envelope = new EventEnvelope<>(
                outboxId,
                messageType,
                "v1",
                jobId,
                now,
                payload
        );
        jdbcTemplate.update(
                sqlLoader.load("regional/lifecycle/insert-job-lifecycle-outbox.sql"),
                new MapSqlParameterSource()
                        .addValue("outboxId", outboxId)
                        .addValue("jobId", jobId)
                        .addValue("eventType", messageType)
                        .addValue("topic", topic)
                        .addValue("payload", jsonbMapper.toJsonb(envelope))
                        .addValue("status", "PENDING")
                        .addValue("availableAt", timestamp(now))
                        .addValue("createdAt", timestamp(now))
        );
    }

    private void markTerminalAttempt(
            AttemptCompletedEvent event,
            AttemptStatus status,
            String failureReason,
            Integer exitCode,
            Instant finishedAt
    ) {
        markTerminalAttempt(
                event.attemptId(),
                status,
                failureReason,
                exitCode,
                event.stdoutPath(),
                event.stderrPath(),
                event.artifactDir(),
                finishedAt
        );
    }

    private void markTerminalAttempt(
            AttemptFailedEvent event,
            AttemptStatus status,
            String failureReason,
            Integer exitCode,
            Instant finishedAt
    ) {
        markTerminalAttempt(
                event.attemptId(),
                status,
                failureReason,
                exitCode,
                event.stdoutPath(),
                event.stderrPath(),
                event.artifactDir(),
                finishedAt
        );
    }

    private void markTerminalAttempt(
            UUID attemptId,
            AttemptStatus status,
            String failureReason,
            Integer exitCode,
            String stdoutPath,
            String stderrPath,
            String artifactDir,
            Instant finishedAt
    ) {
        int updated = jdbcTemplate.update(
                sqlLoader.load("regional/lifecycle/mark-attempt-terminal.sql"),
                new MapSqlParameterSource()
                        .addValue("status", status.name())
                        .addValue("failureReason", failureReason)
                        .addValue("exitCode", exitCode)
                        .addValue("stdoutPath", stdoutPath)
                        .addValue("stderrPath", stderrPath)
                        .addValue("artifactDir", artifactDir)
                        .addValue("finishedAt", timestamp(finishedAt))
                        .addValue("updatedAt", timestamp(finishedAt))
                        .addValue("attemptId", attemptId)
        );
        if (updated != 1) {
            throw new IllegalStateException("Failed to mark attempt " + attemptId + " terminal.");
        }
    }

    private void markCancelledAttempt(AttemptCancelledEvent event) {
        int updated = jdbcTemplate.update(
                sqlLoader.load("regional/lifecycle/mark-attempt-cancelled.sql"),
                new MapSqlParameterSource()
                        .addValue("status", AttemptStatus.CANCELLED.name())
                        .addValue("failureReason", event.reason())
                        .addValue("finishedAt", timestamp(event.cancelledAt()))
                        .addValue("updatedAt", timestamp(event.cancelledAt()))
                        .addValue("attemptId", event.attemptId())
        );
        if (updated != 1) {
            throw new IllegalStateException("Failed to mark attempt " + event.attemptId() + " cancelled.");
        }
    }

    private void markTerminalJob(UUID jobId, UUID attemptId, JobStatus status, String error, Instant finishedAt) {
        int updated = jdbcTemplate.update(
                sqlLoader.load("regional/lifecycle/mark-job-terminal.sql"),
                new MapSqlParameterSource()
                        .addValue("status", status.name())
                        .addValue("lastError", error)
                        .addValue("finishedAt", timestamp(finishedAt))
                        .addValue("updatedAt", timestamp(finishedAt))
                        .addValue("jobId", jobId)
                        .addValue("attemptId", attemptId)
        );
        if (updated != 1) {
            throw new IllegalStateException("Failed to mark job " + jobId + " terminal.");
        }
    }

    private void releaseAllocation(UUID attemptId, Instant releasedAt) {
        jdbcTemplate.update(
                sqlLoader.load("regional/lifecycle/release-active-allocation.sql"),
                new MapSqlParameterSource()
                        .addValue("attemptId", attemptId)
                        .addValue("releasedAt", timestamp(releasedAt))
        );
    }

    private void insertEvent(UUID jobId, UUID attemptId, String eventType, Map<String, Object> payload, Instant createdAt) {
        jdbcTemplate.update(
                sqlLoader.load("regional/lifecycle/insert-attempt-lifecycle-event.sql"),
                new MapSqlParameterSource()
                        .addValue("eventId", UUID.randomUUID())
                        .addValue("jobId", jobId)
                        .addValue("attemptId", attemptId)
                        .addValue("eventType", eventType)
                        .addValue("payload", jsonbMapper.toJsonb(payload))
                        .addValue("createdAt", timestamp(createdAt))
        );
    }

    private Timestamp timestamp(Instant instant) {
        return Timestamp.from(instant);
    }

    private record LifecycleState(
            UUID jobId,
            JobStatus jobStatus,
            UUID currentAttemptId,
            UUID attemptId,
            int attemptNumber,
            AttemptStatus attemptStatus,
            UUID workerId,
            int assignmentGeneration,
            String fencingToken,
            int retryCount,
            int maxRetries
    ) {
    }

    private record FailureOutcome(String message) {
    }
}
