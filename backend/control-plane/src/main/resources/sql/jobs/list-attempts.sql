SELECT
    a.id AS attempt_id,
    a.job_id,
    a.attempt_number,
    a.status,
    a.cluster_id,
    c.name AS cluster_name,
    c.region,
    a.worker_id,
    w.name AS worker_name,
    a.started_at,
    a.finished_at,
    a.exit_code,
    a.stdout_path,
    a.stderr_path,
    a.artifact_dir
FROM job_attempts a
JOIN jobs j ON j.id = a.job_id
JOIN job_submissions s ON s.id = j.submission_id
LEFT JOIN clusters c ON c.id = a.cluster_id
LEFT JOIN workers w ON w.id = a.worker_id
WHERE a.job_id = :jobId AND s.user_id = :userId
ORDER BY a.attempt_number
