SELECT
    j.id AS job_id,
    j.status AS job_status,
    j.current_attempt_id,
    a.id AS attempt_id,
    a.attempt_number,
    a.status AS attempt_status,
    c.region,
    a.worker_id,
    w.name AS worker_name,
    a.assignment_generation,
    a.fencing_token
FROM job_attempts a
JOIN jobs j ON j.id = a.job_id
JOIN clusters c ON c.id = a.cluster_id
LEFT JOIN workers w ON w.id = a.worker_id
WHERE a.id = :attemptId
FOR UPDATE OF a, j
