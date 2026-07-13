SELECT
    j.id,
    s.name,
    s.image,
    s.command,
    s.preferred_region,
    s.region_mode,
    s.priority,
    j.status,
    j.queued_at,
    j.started_at,
    j.finished_at
FROM jobs j
JOIN job_submissions s ON s.id = j.submission_id
WHERE s.user_id = :userId
ORDER BY j.created_at DESC
LIMIT 100
