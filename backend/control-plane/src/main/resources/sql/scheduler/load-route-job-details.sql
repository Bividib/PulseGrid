SELECT s.image, s.command, s.environment::text, s.timeout_seconds
FROM jobs j
JOIN job_submissions s ON s.id = j.submission_id
WHERE j.id = :jobId
