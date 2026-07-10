UPDATE jobs
SET status = :status,
    updated_at = :updatedAt
WHERE id = :jobId
  AND current_attempt_id = :attemptId
  AND status IN ('SCHEDULED', 'STARTING', 'RUNNING')
