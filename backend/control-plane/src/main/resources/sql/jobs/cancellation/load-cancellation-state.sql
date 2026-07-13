SELECT
    j.id AS job_id,
    j.status AS job_status,
    a.id AS attempt_id,
    a.attempt_number,
    a.status AS attempt_status,
    c.region,
    a.worker_id,
    w.name AS worker_name,
    a.assignment_generation,
    a.fencing_token
FROM jobs j
JOIN job_submissions s ON s.id = j.submission_id
LEFT JOIN job_attempts a ON a.id = j.current_attempt_id
LEFT JOIN clusters c ON c.id = a.cluster_id
LEFT JOIN workers w ON w.id = a.worker_id
WHERE j.id = :jobId AND s.user_id = :userId
FOR UPDATE OF j
