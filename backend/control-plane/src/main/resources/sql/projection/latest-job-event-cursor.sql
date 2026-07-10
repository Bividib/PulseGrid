SELECT
    id AS event_id,
    created_at
FROM job_events
ORDER BY created_at DESC, id DESC
LIMIT 1
