SELECT
    j.id AS job_id,
    j.status AS job_status,
    j.current_attempt_id,
    a.id AS attempt_id,
    a.attempt_number,
    a.status AS attempt_status,
    a.worker_id,
    a.assignment_generation,
    a.fencing_token,
    j.retry_count,
    s.max_retries
FROM job_attempts a
JOIN jobs j ON j.id = a.job_id
JOIN job_submissions s ON s.id = j.submission_id
WHERE a.id = :attemptId
FOR UPDATE OF a, j
