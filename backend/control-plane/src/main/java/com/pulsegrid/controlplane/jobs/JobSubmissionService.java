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
import com.pulsegrid.controlplane.projection.PublicPayloadSanitizer;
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
import java.util.Locale;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.Map;

@Service
public class JobSubmissionService {
    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final JsonbMapper jsonbMapper;
    private final SqlLoader sqlLoader;
    private final JobAdmissionController jobAdmissionController;
    private final Clock clock;
    private final PublicPayloadSanitizer payloadSanitizer;

    public JobSubmissionService(
            NamedParameterJdbcTemplate jdbcTemplate,
            JsonbMapper jsonbMapper,
            SqlLoader sqlLoader,
            JobAdmissionController jobAdmissionController,
            Clock clock,
            PublicPayloadSanitizer payloadSanitizer
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.jsonbMapper = jsonbMapper;
        this.sqlLoader = sqlLoader;
        this.jobAdmissionController = jobAdmissionController;
        this.clock = clock;
        this.payloadSanitizer = payloadSanitizer;
    }

    @Transactional
    public JobSubmissionResult submit(UUID userId, JobSubmissionRequest request) {
        jobAdmissionController.requireAccepted(request);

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
                        .addValue("deadlineAt", request.deadlineAt() == null ? null : timestamp(request.deadlineAt()))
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
                    sqlLoader.load("jobs/insert-job-queued-event.sql"),
                    new MapSqlParameterSource()
                            .addValue("eventId", eventId)
                            .addValue("jobId", jobId)
                            .addValue("eventType", MessageTypes.JOB_QUEUED)
                            .addValue("payload", jsonbMapper.toJsonb(Map.of("submissionId", submissionId)))
                            .addValue("createdAt", timestamp(now))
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

    public JobPage list(UUID userId, JobListQuery query) {
        return list(userId, query, null);
    }

    public JobPage listForCluster(UUID userId, UUID clusterId, JobListQuery query) {
        return list(userId, query, clusterId);
    }

    public TagSuggestions tagSuggestions(UUID userId, String query, int limit) {
        String normalizedQuery = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        var parameters = new MapSqlParameterSource()
                .addValue("userId", userId)
                .addValue("query", "%" + escapeLike(normalizedQuery) + "%")
                .addValue("limit", limit * 10);
        List<java.util.Map.Entry<String, String>> rows = jdbcTemplate.query("""
                SELECT tag.key, tag.value
                FROM job_submissions submission
                CROSS JOIN LATERAL jsonb_each_text(submission.tags) tag
                WHERE submission.user_id = :userId
                  AND (:query = '%%' OR lower(tag.key) LIKE :query ESCAPE '\\'
                       OR lower(tag.value) LIKE :query ESCAPE '\\')
                GROUP BY tag.key, tag.value
                ORDER BY tag.key, tag.value
                LIMIT :limit
                """, parameters, (resultSet, rowNumber) ->
                java.util.Map.entry(resultSet.getString("key"), resultSet.getString("value")));
        List<String> keys = new ArrayList<>();
        LinkedHashMap<String, List<String>> values = new LinkedHashMap<>();
        for (var row : rows) {
            if (!keys.contains(row.getKey()) && keys.size() < limit) keys.add(row.getKey());
            List<String> keyValues = values.computeIfAbsent(row.getKey(), ignored -> new ArrayList<>());
            if (keyValues.size() < limit) keyValues.add(row.getValue());
        }
        return new TagSuggestions(keys, values);
    }

    private JobPage list(UUID userId, JobListQuery query, UUID exactClusterId) {
        StringBuilder where = new StringBuilder(" WHERE s.user_id=:userId");
        MapSqlParameterSource params = new MapSqlParameterSource("userId", userId);
        if (query.q()!=null && !query.q().isBlank()) { where.append(" AND (lower(s.name) LIKE :q ESCAPE '\\' OR lower(s.image) LIKE :q ESCAPE '\\')"); params.addValue("q", "%"+escapeLike(query.q().trim().toLowerCase(Locale.ROOT))+"%"); }
        if (!query.statuses().isEmpty()) { where.append(" AND j.status IN (:statuses)"); params.addValue("statuses", query.statuses()); }
        if (exactClusterId != null) { where.append(" AND a.cluster_id=:clusterId"); params.addValue("clusterId", exactClusterId); }
        else if (query.region()!=null && !query.region().isBlank()) { where.append(" AND c.region=:region"); params.addValue("region",query.region()); }
        if (query.workerId()!=null) {
            where.append(" AND EXISTS (SELECT 1 FROM job_attempts worker_attempt WHERE worker_attempt.job_id=j.id AND worker_attempt.worker_id=:workerId)");
            params.addValue("workerId", query.workerId());
        } else if (query.workerName()!=null && !query.workerName().isBlank()) {
            where.append(" AND EXISTS (SELECT 1 FROM job_attempts worker_attempt JOIN workers matching_worker ON matching_worker.id=worker_attempt.worker_id WHERE worker_attempt.job_id=j.id AND lower(matching_worker.name) LIKE :workerName ESCAPE '\\')");
            params.addValue("workerName", "%"+escapeLike(query.workerName().toLowerCase(Locale.ROOT))+"%");
        }
        if (query.priority()!=null) { where.append(" AND s.priority=:priority"); params.addValue("priority",query.priority()); }
        if (query.createdFrom()!=null) { where.append(" AND j.created_at>=:createdFrom"); params.addValue("createdFrom",timestamp(query.createdFrom())); }
        if (query.createdTo()!=null) { where.append(" AND j.created_at<=:createdTo"); params.addValue("createdTo",timestamp(query.createdTo())); }
        String from = " FROM jobs j JOIN job_submissions s ON s.id=j.submission_id LEFT JOIN job_attempts a ON a.id=j.current_attempt_id LEFT JOIN clusters c ON c.id=a.cluster_id LEFT JOIN workers w ON w.id=a.worker_id";
        Long total = jdbcTemplate.queryForObject("SELECT count(*)"+from+where, params, Long.class);
        params.addValue("limit",query.size()).addValue("offset",query.offset());
        List<JobSummary> items = jdbcTemplate.query("""
                SELECT j.id,s.name,s.image,s.command,j.status,s.priority,s.preferred_region,s.region_mode,
                  j.created_at,j.queued_at,j.routed_at,j.started_at,j.finished_at,j.current_attempt_id,
                  a.status current_attempt_status,a.cluster_id,c.name cluster_name,c.region actual_region,
                  a.worker_id,w.name worker_name,j.retry_count,j.next_retry_at,j.last_error
                """+from+where+" ORDER BY "+query.orderBy()+" LIMIT :limit OFFSET :offset", params, (rs,row)->summary(rs));
        long count=total==null?0:total;
        return new JobPage(items,query.page(),query.size(),count,(int)Math.ceil((double)count/query.size()),query.sort());
    }

    private JobSummary summary(java.sql.ResultSet rs) throws java.sql.SQLException { return new JobSummary(
            rs.getObject("id",UUID.class),rs.getString("name"),rs.getString("image"),rs.getString("command"),rs.getString("status"),rs.getInt("priority"),
            rs.getString("preferred_region"),rs.getString("region_mode"),instant(rs.getTimestamp("created_at")),instant(rs.getTimestamp("queued_at")),
            instant(rs.getTimestamp("routed_at")),instant(rs.getTimestamp("started_at")),instant(rs.getTimestamp("finished_at")),rs.getObject("current_attempt_id",UUID.class),
            rs.getString("current_attempt_status"),rs.getObject("cluster_id",UUID.class),rs.getString("cluster_name"),rs.getString("actual_region"),
            rs.getObject("worker_id",UUID.class),rs.getString("worker_name"),rs.getInt("retry_count"),instant(rs.getTimestamp("next_retry_at")),
            payloadSanitizer.failureSummary(rs.getString("status"), null)); }

    private String escapeLike(String value) { return value.replace("\\","\\\\").replace("%","\\%").replace("_","\\_"); }

    public JobDetail get(UUID userId, UUID jobId) {
        List<JobDetail> results = jdbcTemplate.query(
                sqlLoader.load("jobs/get-detail.sql"),
                new MapSqlParameterSource().addValue("jobId", jobId).addValue("userId", userId),
                (resultSet, rowNumber) -> detail(resultSet)
        );

        return results.stream()
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("Job " + jobId + " was not found."));
    }

    private JobDetail detail(java.sql.ResultSet resultSet) throws java.sql.SQLException {
        java.util.Map<String,String> environment=jsonbMapper.readStringMap(resultSet.getString("environment"));
        java.util.Map<String,String> redacted=new java.util.LinkedHashMap<>();
        java.util.Set<String> sensitive=new java.util.LinkedHashSet<>();
        environment.forEach((key,value)-> { if (isSensitive(key)) sensitive.add(key); else redacted.put(key,value); });
        return new JobDetail(
                        resultSet.getObject("id", UUID.class),
                        resultSet.getObject("submission_id", UUID.class),
                        resultSet.getString("name"),
                        resultSet.getString("image"),
                        resultSet.getString("command"),
                        java.util.Map.copyOf(redacted),
                        java.util.Set.copyOf(sensitive),
                        jsonbMapper.readStringMap(resultSet.getString("tags")),
                        resultSet.getString("preferred_region"),
                        resultSet.getString("region_mode"),
                        resultSet.getInt("requested_cpu"),
                        resultSet.getInt("requested_memory_mb"),
                        resultSet.getObject("requested_vram_mb", Integer.class),
                        resultSet.getInt("priority"),
                        resultSet.getInt("timeout_seconds"),
                        resultSet.getInt("max_retries"),
                        resultSet.getObject("estimated_runtime_seconds",Integer.class),
                        instant(resultSet.getTimestamp("scheduled_for")),
                        instant(resultSet.getTimestamp("deadline_at")),
                        resultSet.getString("status"),
                        resultSet.getInt("retry_count"),
                        instant(resultSet.getTimestamp("next_retry_at")),
                        instant(resultSet.getTimestamp("created_at")),
                        instant(resultSet.getTimestamp("queued_at")),
                        instant(resultSet.getTimestamp("routed_at")),
                        instant(resultSet.getTimestamp("started_at")),
                        instant(resultSet.getTimestamp("finished_at")),
                        payloadSanitizer.failureSummary(
                                resultSet.getString("status"), null),
                        resultSet.getObject("current_attempt_id",UUID.class), resultSet.getString("current_attempt_status"),
                        resultSet.getObject("cluster_id",UUID.class),resultSet.getString("cluster_name"),resultSet.getString("actual_region"),
                        resultSet.getObject("worker_id",UUID.class),resultSet.getString("worker_name")
                );
    }

    private boolean isSensitive(String key) { return key != null && key.toUpperCase(java.util.Locale.ROOT).matches(".*(TOKEN|SECRET|PASSWORD|KEY|CREDENTIAL|AUTH).*"); }

    private Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }

    private Timestamp timestamp(Instant instant) {
        return Timestamp.from(instant);
    }
}

