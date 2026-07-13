INSERT INTO job_events (
    id,
    job_id,
    job_attempt_id,
    event_type,
    payload,
    created_at
)
VALUES (
    :eventId,
    :jobId,
    :attemptId,
    :eventType,
    :payload,
    :createdAt
)
