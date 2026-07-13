UPDATE jobs
SET status = :status,
    current_attempt_id = NULL,
    retry_count = :retryCount,
    next_retry_at = :nextRetryAt,
    last_error = :lastError,
    updated_at = :updatedAt
WHERE id = :jobId
  AND current_attempt_id = :attemptId
  AND status IN ('ROUTED', 'SCHEDULED', 'STARTING', 'RUNNING')
