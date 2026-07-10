WITH candidates AS (
    SELECT id
    FROM outbox_events
    WHERE status IN ('PENDING', 'FAILED')
      AND available_at <= now()
    ORDER BY created_at
    LIMIT :batchSize
    FOR UPDATE SKIP LOCKED
)
UPDATE outbox_events AS outbox
SET available_at = :claimedUntil
FROM candidates
WHERE outbox.id = candidates.id
RETURNING outbox.id, outbox.aggregate_id, outbox.event_type, outbox.topic,
          outbox.payload::text, outbox.publish_attempts
