SELECT
    CASE
        WHEN :stream = 'stdout' THEN stdout_path
        WHEN :stream = 'stderr' THEN stderr_path
        ELSE NULL
    END AS log_path
FROM job_attempts
JOIN jobs j ON j.id = job_attempts.job_id
JOIN job_submissions s ON s.id = j.submission_id
WHERE job_attempts.job_id = :jobId
  AND job_attempts.id = :attemptId
  AND s.user_id = :userId
