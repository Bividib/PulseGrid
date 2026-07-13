SELECT COALESCE(MAX(attempt_number), 0) + 1
FROM job_attempts
WHERE job_id = :jobId
