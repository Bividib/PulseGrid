package com.pulsegrid.controlplane.jobs;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulsegrid.common.domain.JobStatus;
import com.pulsegrid.common.domain.OutboxStatus;
import com.pulsegrid.common.messaging.TopicNames;
import com.pulsegrid.controlplane.api.JobController.JobSubmissionRequest;
import org.postgresql.util.PGobject;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class JobSubmissionService {
    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final JobSubmissionValidator jobSubmissionValidator;

    public JobSubmissionService(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper, JobSubmissionValidator jobSubmissionValidator) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.jobSubmissionValidator = jobSubmissionValidator;
    }

    @Transactional
    public JobSubmissionResult submit(JobSubmissionRequest request) {

        // need to have some validation service to protect bad requests 
        if (!jobSubmissionValidator.validate(request)) {
            throw new IllegalArgumentException("Invalid job submission request");
        }

        UUID userId = request.userId() == null ? defaultUserId() : request.userId();
        UUID submissionId = UUID.randomUUID();
        UUID jobId = UUID.randomUUID();
        Instant now = Instant.now();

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
                jobId, submissionId, JobStatus.QUEUED.name(), now, now, now
        );

        Map<String, Object> payload = Map.of(
                "submissionId", submissionId,
                "jobId", jobId,
                "status", JobStatus.QUEUED.name()
        );

        jdbcTemplate.update("""
                INSERT INTO outbox_events (
                    id, aggregate_type, aggregate_id, event_type, topic, payload, status,
                    publish_attempts, available_at, created_at
                ) VALUES (?, 'job', ?, 'job.queued', ?, ?, ?, 0, ?, ?)
                """,
                UUID.randomUUID(),
                jobId,
                TopicNames.JOB_QUEUED,
                jsonb(payload),
                OutboxStatus.PENDING.name(),
                now,
                now
        );

        return new JobSubmissionResult(submissionId, jobId, JobStatus.QUEUED.name());
    }

    public List<Map<String, Object>> listRecent() {
        return jdbcTemplate.queryForList("""
                SELECT j.id, s.name, s.image, s.command, j.status, j.queued_at, j.started_at, j.finished_at
                FROM jobs j
                JOIN job_submissions s ON s.id = j.submission_id
                ORDER BY j.created_at DESC
                LIMIT 100
                """);
    }

    private UUID defaultUserId() {
        return UUID.fromString("00000000-0000-0000-0000-000000000001");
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

