package com.pulsegrid.controlplane.jobs;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulsegrid.common.domain.JobStatus;
import com.pulsegrid.common.domain.OutboxStatus;
import com.pulsegrid.common.events.EventEnvelope;
import com.pulsegrid.common.events.JobQueuedEvent;
import com.pulsegrid.common.messaging.MessageTypes;
import com.pulsegrid.common.messaging.TopicNames;
import com.pulsegrid.controlplane.admission.JobAdmissionController;
import com.pulsegrid.controlplane.api.JobSubmissionRequest;
import org.postgresql.util.PGobject;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

@Service
public class JobSubmissionService {
    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final JobAdmissionController jobAdmissionController;
    private final Clock clock;

    public JobSubmissionService(
            JdbcTemplate jdbcTemplate,
            ObjectMapper objectMapper,
            JobAdmissionController jobAdmissionController,
            Clock clock
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.jobAdmissionController = jobAdmissionController;
        this.clock = clock;
    }

    @Transactional
    public JobSubmissionResult submit(JobSubmissionRequest request) {
        jobAdmissionController.requireAccepted(request);

        UUID userId = request.userId() == null ? defaultUserId() : request.userId();
        UUID submissionId = UUID.randomUUID();
        UUID jobId = UUID.randomUUID();
        Instant now = clock.instant();
        boolean dueNow = request.scheduledFor() == null || !request.scheduledFor().isAfter(now);
        JobStatus initialStatus = dueNow ? JobStatus.QUEUED : JobStatus.CREATED;
        Instant queuedAt = dueNow ? now : null;

        jdbcTemplate.update("""
                INSERT INTO job_submissions (
                    id, user_id, name, image, command, environment, preferred_region, region_mode,
                    requested_cpu, requested_memory_mb, requested_vram_mb, priority, timeout_seconds,
                    max_retries, estimated_runtime_seconds, scheduled_for, tags, created_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                submissionId,
                userId,
                request.name(),
                request.image(),
                request.command(),
                jsonb(request.environment()),
                request.preferredRegion(),
                request.regionMode().name(),
                request.requestedCpu(),
                request.requestedMemoryMb(),
                request.requestedVramMb(),
                request.priority(),
                request.timeoutSeconds(),
                request.maxRetries(),
                request.estimatedRuntimeSeconds(),
                request.scheduledFor(),
                jsonb(request.tags()),
                now
        );

        jdbcTemplate.update("""
                INSERT INTO jobs (
                    id, submission_id, status, retry_count, queued_at, created_at, updated_at
                ) VALUES (?, ?, ?, 0, ?, ?, ?)
                """,
                jobId, submissionId, initialStatus.name(), queuedAt, now, now
        );

        if (dueNow) {
            UUID eventId = UUID.randomUUID();
            EventEnvelope<JobQueuedEvent> envelope = new EventEnvelope<>(
                    eventId,
                    MessageTypes.JOB_QUEUED,
                    "v1",
                    jobId,
                    now,
                    new JobQueuedEvent(submissionId, jobId, now)
            );

            jdbcTemplate.update("""
                    INSERT INTO outbox_events (
                        id, aggregate_type, aggregate_id, event_type, topic, payload, status,
                        publish_attempts, available_at, created_at
                    ) VALUES (?, 'job', ?, 'job.queued', ?, ?, ?, 0, ?, ?)
                    """,
                    eventId,
                    jobId,
                    TopicNames.JOB_QUEUED,
                    jsonb(envelope),
                    OutboxStatus.PENDING.name(),
                    now,
                    now
            );
        }

        return new JobSubmissionResult(submissionId, jobId, initialStatus.name());
    }

    public List<JobSummary> listRecent() {
        return jdbcTemplate.query("""
                SELECT j.id, s.name, s.image, s.command, j.status, j.queued_at, j.started_at, j.finished_at
                FROM jobs j
                JOIN job_submissions s ON s.id = j.submission_id
                ORDER BY j.created_at DESC
                LIMIT 100
                """,
                (resultSet, rowNumber) -> new JobSummary(
                        resultSet.getObject("id", UUID.class),
                        resultSet.getString("name"),
                        resultSet.getString("image"),
                        resultSet.getString("command"),
                        resultSet.getString("status"),
                        instant(resultSet.getTimestamp("queued_at")),
                        instant(resultSet.getTimestamp("started_at")),
                        instant(resultSet.getTimestamp("finished_at"))
                )
        );
    }

    public JobDetail get(UUID jobId) {
        List<JobDetail> results = jdbcTemplate.query("""
                SELECT
                    j.id, j.submission_id, s.name, s.image, s.command, s.preferred_region, s.region_mode,
                    s.requested_cpu, s.requested_memory_mb, s.requested_vram_mb, s.priority,
                    s.timeout_seconds, s.max_retries, s.scheduled_for, j.status, j.retry_count,
                    j.next_retry_at, j.queued_at, j.routed_at, j.started_at, j.finished_at, j.last_error
                FROM jobs j
                JOIN job_submissions s ON s.id = j.submission_id
                WHERE j.id = ?
                """,
                (resultSet, rowNumber) -> new JobDetail(
                        resultSet.getObject("id", UUID.class),
                        resultSet.getObject("submission_id", UUID.class),
                        resultSet.getString("name"),
                        resultSet.getString("image"),
                        resultSet.getString("command"),
                        resultSet.getString("preferred_region"),
                        resultSet.getString("region_mode"),
                        resultSet.getInt("requested_cpu"),
                        resultSet.getInt("requested_memory_mb"),
                        resultSet.getObject("requested_vram_mb", Integer.class),
                        resultSet.getInt("priority"),
                        resultSet.getInt("timeout_seconds"),
                        resultSet.getInt("max_retries"),
                        instant(resultSet.getTimestamp("scheduled_for")),
                        resultSet.getString("status"),
                        resultSet.getInt("retry_count"),
                        instant(resultSet.getTimestamp("next_retry_at")),
                        instant(resultSet.getTimestamp("queued_at")),
                        instant(resultSet.getTimestamp("routed_at")),
                        instant(resultSet.getTimestamp("started_at")),
                        instant(resultSet.getTimestamp("finished_at")),
                        resultSet.getString("last_error")
                ),
                jobId
        );

        return results.stream()
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("Job " + jobId + " was not found."));
    }

    private UUID defaultUserId() {
        return UUID.fromString("00000000-0000-0000-0000-000000000001");
    }

    private Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }

    private PGobject jsonb(Object value) {
        try {
            PGobject object = new PGobject();
            object.setType("jsonb");
            object.setValue(objectMapper.writeValueAsString(value == null ? Map.of() : value));
            return object;
        } catch (JsonProcessingException | SQLException ex) {
            throw new IllegalArgumentException("Failed to create JSONB value", ex);
        }
    }
}

