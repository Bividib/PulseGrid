UPDATE jobs
SET status = :status,
    last_error = :lastError,
    finished_at = :finishedAt,
    next_retry_at = NULL,
    updated_at = :updatedAt
WHERE id = :jobId
  AND current_attempt_id = :attemptId
  AND status IN ('ROUTED', 'SCHEDULED', 'STARTING', 'RUNNING', 'CANCEL_REQUESTED')
