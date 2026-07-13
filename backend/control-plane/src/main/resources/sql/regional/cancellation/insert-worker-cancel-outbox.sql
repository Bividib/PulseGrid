INSERT INTO outbox_events (
    id,
    aggregate_type,
    aggregate_id,
    event_type,
    topic,
    payload,
    status,
    publish_attempts,
    available_at,
    created_at
)
VALUES (
    :outboxId,
    'job_attempt',
    :attemptId,
    :eventType,
    :topic,
    :payload,
    :status,
    0,
    :availableAt,
    :createdAt
)
