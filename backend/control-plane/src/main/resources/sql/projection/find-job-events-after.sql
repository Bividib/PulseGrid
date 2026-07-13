SELECT
    s.user_id AS owner_id,
    e.id AS event_id,
    e.event_type,
    e.job_id,
    e.job_attempt_id AS attempt_id,
    e.payload::text,
    e.created_at,
    j.status AS job_status,
    a.status AS attempt_status,
    s.name AS job_name
FROM job_events e
JOIN jobs j ON j.id = e.job_id
JOIN job_submissions s ON s.id = j.submission_id
LEFT JOIN job_attempts a ON a.id = e.job_attempt_id
WHERE (CAST(:cursorCreatedAt AS TIMESTAMPTZ) IS NULL)
   OR e.created_at > CAST(:cursorCreatedAt AS TIMESTAMPTZ)
   OR (e.created_at = CAST(:cursorCreatedAt AS TIMESTAMPTZ) AND e.id > :cursorEventId)
ORDER BY e.created_at, e.id
LIMIT :limit
