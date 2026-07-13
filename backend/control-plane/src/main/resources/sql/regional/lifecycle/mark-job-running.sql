UPDATE jobs
SET status = :status,
    started_at = :startedAt,
    updated_at = :updatedAt
WHERE id = :jobId
  AND current_attempt_id = :attemptId
  AND status = 'SCHEDULED'
