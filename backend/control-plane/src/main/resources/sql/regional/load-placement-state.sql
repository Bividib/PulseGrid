SELECT
    j.id AS job_id,
    j.status AS job_status,
    j.current_attempt_id,
    a.id AS attempt_id,
    a.attempt_number,
    a.status AS attempt_status,
    a.cluster_id,
    a.worker_id AS attempt_worker_id,
    a.assignment_generation,
    w.cluster_id AS worker_cluster_id,
    w.status AS worker_status,
    w.routing_enabled AS worker_routing_enabled,
    w.total_cpu AS worker_total_cpu,
    w.total_memory_mb AS worker_total_memory_mb,
    w.total_vram_mb AS worker_total_vram_mb
FROM job_attempts a
JOIN jobs j ON j.id = a.job_id
JOIN workers w ON w.id = :workerId
WHERE a.id = :attemptId
FOR UPDATE OF a, j, w
