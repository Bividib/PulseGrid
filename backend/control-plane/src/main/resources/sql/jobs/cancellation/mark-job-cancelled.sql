UPDATE jobs
SET status = :status,
    last_error = :lastError,
    finished_at = :finishedAt,
    next_retry_at = NULL,
    updated_at = :updatedAt
WHERE id = :jobId
  AND status IN ('CREATED', 'QUEUED', 'RETRYING', 'ROUTED', 'SCHEDULED', 'STARTING', 'RUNNING')
