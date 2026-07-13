SELECT
    CASE
        WHEN :stream = 'stdout' THEN stdout_path
        WHEN :stream = 'stderr' THEN stderr_path
        ELSE NULL
    END AS log_path
FROM job_attempts
WHERE job_id = :jobId
  AND id = :attemptId
