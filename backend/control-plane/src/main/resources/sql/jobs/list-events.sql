SELECT
    e.id AS event_id,
    e.job_id,
    e.job_attempt_id AS attempt_id,
    e.event_type,
    e.payload::text,
    e.created_at
FROM job_events e
JOIN jobs j ON j.id = e.job_id
JOIN job_submissions s ON s.id = j.submission_id
WHERE e.job_id = :jobId AND s.user_id = :userId
ORDER BY e.created_at, e.id
