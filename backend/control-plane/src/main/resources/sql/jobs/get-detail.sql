SELECT
    j.id, j.submission_id, s.name, s.image, s.command, s.environment::text, s.tags::text, s.preferred_region, s.region_mode,
    s.requested_cpu, s.requested_memory_mb, s.requested_vram_mb, s.priority,
    s.timeout_seconds, s.max_retries, s.estimated_runtime_seconds, s.scheduled_for, s.deadline_at, j.status, j.retry_count,
    j.next_retry_at, j.created_at, j.queued_at, j.routed_at, j.started_at, j.finished_at, j.last_error,
    j.current_attempt_id, a.status current_attempt_status, a.cluster_id, c.name cluster_name, c.region actual_region,
    a.worker_id, w.name worker_name
FROM jobs j
JOIN job_submissions s ON s.id = j.submission_id
LEFT JOIN job_attempts a ON a.id=j.current_attempt_id
LEFT JOIN clusters c ON c.id=a.cluster_id
LEFT JOIN workers w ON w.id=a.worker_id
WHERE j.id = :jobId AND s.user_id = :userId
