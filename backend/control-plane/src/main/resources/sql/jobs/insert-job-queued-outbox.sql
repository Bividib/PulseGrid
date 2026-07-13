INSERT INTO outbox_events (
    id, aggregate_type, aggregate_id, event_type, topic, payload, status,
    publish_attempts, available_at, created_at
) VALUES (
    :eventId, 'job', :jobId, 'job.queued', :topic, :payload, :status, 0, :availableAt, :createdAt
)
