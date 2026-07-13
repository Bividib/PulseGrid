SELECT
    j.id, j.submission_id, s.name, s.image, s.command, s.preferred_region, s.region_mode,
    s.requested_cpu, s.requested_memory_mb, s.requested_vram_mb, s.priority,
    s.timeout_seconds, s.max_retries, s.scheduled_for, j.status, j.retry_count,
    j.next_retry_at, j.queued_at, j.routed_at, j.started_at, j.finished_at, j.last_error
FROM jobs j
JOIN job_submissions s ON s.id = j.submission_id
WHERE j.id = :jobId
