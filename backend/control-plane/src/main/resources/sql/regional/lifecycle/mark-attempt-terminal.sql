UPDATE job_attempts
SET status = :status,
    failure_reason = :failureReason,
    exit_code = :exitCode,
    stdout_path = :stdoutPath,
    stderr_path = :stderrPath,
    artifact_dir = :artifactDir,
    finished_at = :finishedAt,
    updated_at = :updatedAt
WHERE id = :attemptId
  AND status IN ('ROUTED_TO_CLUSTER', 'ASSIGNED', 'STARTING', 'RUNNING')
