UPDATE outbox_events
SET status = 'PUBLISHED',
    published_at = now(),
    publish_attempts = publish_attempts + 1,
    last_error = NULL
WHERE id = :id
  AND status IN ('PENDING', 'FAILED')
