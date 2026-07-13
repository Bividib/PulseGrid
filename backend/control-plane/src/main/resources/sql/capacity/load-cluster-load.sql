SELECT
    COALESCE(SUM(ra.cpu_reserved), 0) AS reserved_cpu,
    COALESCE(SUM(ra.memory_mb_reserved), 0) AS reserved_memory_mb,
    COALESCE(SUM(COALESCE(ra.vram_mb_reserved, 0)), 0) AS reserved_vram_mb,
    COUNT(DISTINCT a.id) FILTER (
        WHERE a.status IN ('ASSIGNED', 'STARTING', 'RUNNING')
    ) AS running_attempts,
    COUNT(DISTINCT a.id) FILTER (
        WHERE a.status IN ('ROUTED_TO_CLUSTER', 'ASSIGNED', 'STARTING', 'RUNNING')
    ) AS queue_depth
FROM job_attempts a
LEFT JOIN resource_allocations ra
    ON ra.job_attempt_id = a.id
   AND ra.active = TRUE
WHERE a.cluster_id = :clusterId
