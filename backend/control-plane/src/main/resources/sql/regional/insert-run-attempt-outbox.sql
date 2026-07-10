INSERT INTO outbox_events (
    id,
    aggregate_type,
    aggregate_id,
    event_type,
    topic,
    payload,
    status,
    available_at,
    created_at
)
VALUES (
    :outboxId,
    'attempt',
    :attemptId,
    :eventType,
    :topic,
    :payload,
    :status,
    :availableAt,
    :createdAt
)
