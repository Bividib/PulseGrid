UPDATE outbox_events
SET status = :status,
    publish_attempts = publish_attempts + 1,
    available_at = :availableAt,
    last_error = :lastError
WHERE id = :id
  AND status IN ('PENDING', 'FAILED')
