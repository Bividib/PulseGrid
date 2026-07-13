UPDATE job_attempts
SET status = :status,
    worker_id = :workerId,
    assignment_generation = :assignmentGeneration,
    fencing_token = :fencingToken,
    lease_expires_at = :leaseExpiresAt,
    updated_at = :updatedAt
WHERE id = :attemptId
  AND status = 'ROUTED_TO_CLUSTER'
  AND worker_id IS NULL
