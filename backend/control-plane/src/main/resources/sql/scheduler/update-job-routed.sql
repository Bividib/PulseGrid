UPDATE jobs
SET status = :status,
    current_attempt_id = :attemptId,
    routed_at = :routedAt,
    updated_at = :updatedAt
WHERE id = :jobId
  AND current_attempt_id IS NULL
  AND status IN ('CREATED', 'QUEUED', 'RETRYING')
