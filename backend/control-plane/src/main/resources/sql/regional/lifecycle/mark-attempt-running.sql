UPDATE job_attempts
SET status = :status,
    container_id = :containerId,
    started_at = :startedAt,
    lease_expires_at = NULL,
    updated_at = :updatedAt
WHERE id = :attemptId
  AND status = 'ASSIGNED'
