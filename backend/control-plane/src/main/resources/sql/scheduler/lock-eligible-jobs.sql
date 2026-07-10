SELECT
    j.id, j.submission_id, j.status, j.queued_at, j.next_retry_at,
    s.priority, s.estimated_runtime_seconds, s.preferred_region, s.region_mode,
    s.requested_cpu, s.requested_memory_mb, s.requested_vram_mb, s.tags::text
FROM jobs j
JOIN job_submissions s ON s.id = j.submission_id
WHERE j.current_attempt_id IS NULL
  AND (
    j.status = 'QUEUED'
    OR (j.status = 'RETRYING' AND j.next_retry_at <= now())
  )
ORDER BY COALESCE(j.next_retry_at, j.queued_at), j.queued_at, j.id
LIMIT :limit
FOR UPDATE OF j SKIP LOCKED
