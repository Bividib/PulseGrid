INSERT INTO job_attempts (
    id, job_id, attempt_number, status, cluster_id, created_at, updated_at
) VALUES (
    :attemptId, :jobId, :attemptNumber, :status, :clusterId, :createdAt, :updatedAt
)
