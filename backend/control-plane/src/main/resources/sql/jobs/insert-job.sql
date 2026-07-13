INSERT INTO jobs (
    id, submission_id, status, retry_count, queued_at, created_at, updated_at
) VALUES (
    :jobId, :submissionId, :status, 0, :queuedAt, :createdAt, :updatedAt
)
