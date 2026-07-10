SELECT
    e.id AS event_id,
    e.job_id,
    e.job_attempt_id AS attempt_id,
    e.event_type,
    e.payload::text,
    e.created_at
FROM job_events e
WHERE e.job_id = :jobId
ORDER BY e.created_at, e.id
