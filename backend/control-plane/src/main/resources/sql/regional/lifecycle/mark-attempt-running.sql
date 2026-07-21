UPDATE job_attempts a
SET status = :status,
    container_id = :containerId,
    stdout_path = :stdoutPath,
    stderr_path = :stderrPath,
    artifact_dir = :artifactDir,
    started_at = :startedAt,
    lease_expires_at = CAST(:startedAt AS timestamptz) + (s.timeout_seconds * INTERVAL '1 second'),
    updated_at = :updatedAt
FROM jobs j
JOIN job_submissions s ON s.id = j.submission_id
WHERE a.id = :attemptId
  AND a.job_id = j.id
  AND a.status = 'ASSIGNED'
