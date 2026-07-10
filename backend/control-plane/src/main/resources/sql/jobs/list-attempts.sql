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
    a.lease_expires_at,
    a.started_at,
    a.finished_at,
    a.exit_code,
    a.failure_reason,
    a.stdout_path,
    a.stderr_path,
    a.artifact_dir
FROM job_attempts a
LEFT JOIN clusters c ON c.id = a.cluster_id
LEFT JOIN workers w ON w.id = a.worker_id
WHERE a.job_id = :jobId
ORDER BY a.attempt_number
