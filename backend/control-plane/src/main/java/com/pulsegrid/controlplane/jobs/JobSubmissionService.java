package com.pulsegrid.controlplane.jobs;

import com.pulsegrid.common.domain.JobStatus;
import com.pulsegrid.common.domain.OutboxStatus;
import com.pulsegrid.common.events.EventEnvelope;
import com.pulsegrid.common.events.JobQueuedEvent;
import com.pulsegrid.common.messaging.MessageTypes;
import com.pulsegrid.common.messaging.TopicNames;
import com.pulsegrid.controlplane.admission.JobAdmissionController;
import com.pulsegrid.controlplane.api.JobSubmissionRequest;
import com.pulsegrid.controlplane.persistence.JsonbMapper;
import com.pulsegrid.controlplane.persistence.SqlLoader;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

@Service
public class JobSubmissionService {
    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final JsonbMapper jsonbMapper;
    private final SqlLoader sqlLoader;
    private final JobAdmissionController jobAdmissionController;
    private final Clock clock;

    public JobSubmissionService(
            NamedParameterJdbcTemplate jdbcTemplate,
            JsonbMapper jsonbMapper,
            SqlLoader sqlLoader,
            JobAdmissionController jobAdmissionController,
            Clock clock
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.jsonbMapper = jsonbMapper;
        this.sqlLoader = sqlLoader;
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

        jdbcTemplate.update(
                sqlLoader.load("jobs/insert-submission.sql"),
                new MapSqlParameterSource()
                        .addValue("submissionId", submissionId)
                        .addValue("userId", userId)
                        .addValue("name", request.name())
                        .addValue("image", request.image())
                        .addValue("command", request.command())
                        .addValue("environment", jsonbMapper.toJsonb(request.environment()))
                        .addValue("preferredRegion", request.preferredRegion())
                        .addValue("regionMode", request.regionMode().name())
                        .addValue("requestedCpu", request.requestedCpu())
                        .addValue("requestedMemoryMb", request.requestedMemoryMb())
                        .addValue("requestedVramMb", request.requestedVramMb())
                        .addValue("priority", request.priority())
                        .addValue("timeoutSeconds", request.timeoutSeconds())
                        .addValue("maxRetries", request.maxRetries())
                        .addValue("estimatedRuntimeSeconds", request.estimatedRuntimeSeconds())
                        .addValue("scheduledFor", request.scheduledFor() == null ? null : timestamp(request.scheduledFor()))
                        .addValue("tags", jsonbMapper.toJsonb(request.tags()))
                        .addValue("createdAt", timestamp(now))
        );

        jdbcTemplate.update(
                sqlLoader.load("jobs/insert-job.sql"),
                new MapSqlParameterSource()
                        .addValue("jobId", jobId)
                        .addValue("submissionId", submissionId)
                        .addValue("status", initialStatus.name())
                        .addValue("queuedAt", queuedAt == null ? null : timestamp(queuedAt))
                        .addValue("createdAt", timestamp(now))
                        .addValue("updatedAt", timestamp(now))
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

            jdbcTemplate.update(
                    sqlLoader.load("jobs/insert-job-queued-outbox.sql"),
                    new MapSqlParameterSource()
                            .addValue("eventId", eventId)
                            .addValue("jobId", jobId)
                            .addValue("topic", TopicNames.JOB_QUEUED)
                            .addValue("payload", jsonbMapper.toJsonb(envelope))
                            .addValue("status", OutboxStatus.PENDING.name())
                            .addValue("availableAt", timestamp(now))
                            .addValue("createdAt", timestamp(now))
            );
        }

        return new JobSubmissionResult(submissionId, jobId, initialStatus.name());
    }

    public List<JobSummary> listRecent() {
        return jdbcTemplate.query(
                sqlLoader.load("jobs/list-recent.sql"),
                new MapSqlParameterSource(),
                (resultSet, rowNumber) -> new JobSummary(
                        resultSet.getObject("id", UUID.class),
                        resultSet.getString("name"),
                        resultSet.getString("image"),
                        resultSet.getString("command"),
                        resultSet.getString("preferred_region"),
                        resultSet.getString("region_mode"),
                        resultSet.getInt("priority"),
                        resultSet.getString("status"),
                        instant(resultSet.getTimestamp("queued_at")),
                        instant(resultSet.getTimestamp("started_at")),
                        instant(resultSet.getTimestamp("finished_at"))
                )
        );
    }

    public JobDetail get(UUID jobId) {
        List<JobDetail> results = jdbcTemplate.query(
                sqlLoader.load("jobs/get-detail.sql"),
                new MapSqlParameterSource("jobId", jobId),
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
                )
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

    private Timestamp timestamp(Instant instant) {
        return Timestamp.from(instant);
    }
}

