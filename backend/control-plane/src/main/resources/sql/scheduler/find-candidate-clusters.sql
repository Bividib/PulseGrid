WITH worker_capacity AS (
    SELECT
        w.cluster_id,
        w.id AS worker_id,
        w.total_cpu - COALESCE(SUM(ra.cpu_reserved), 0) AS available_cpu,
        w.total_memory_mb - COALESCE(SUM(ra.memory_mb_reserved), 0) AS available_memory_mb,
        CASE
            WHEN w.total_vram_mb IS NULL THEN NULL
            ELSE w.total_vram_mb - COALESCE(SUM(COALESCE(ra.vram_mb_reserved, 0)), 0)
        END AS available_vram_mb
    FROM workers w
    LEFT JOIN job_attempts a
        ON a.worker_id = w.id
       AND a.status IN ('ASSIGNED', 'STARTING', 'RUNNING')
    LEFT JOIN resource_allocations ra
        ON ra.job_attempt_id = a.id
       AND ra.active = TRUE
    WHERE w.status = 'READY'
      AND w.routing_enabled = TRUE
      AND w.drain_requested = FALSE
    GROUP BY w.cluster_id, w.id, w.total_cpu, w.total_memory_mb, w.total_vram_mb
)
SELECT
    c.id, c.name, c.region, c.status, c.total_cpu, c.total_memory_mb, c.total_vram_mb,
    c.capacity_snapshot::text, c.last_capacity_report_at, c.tags::text,
    wc.available_cpu AS worker_available_cpu,
    wc.available_memory_mb AS worker_available_memory_mb,
    wc.available_vram_mb AS worker_available_vram_mb,
    (
        SELECT COUNT(*)
        FROM job_attempts a
        WHERE a.cluster_id = c.id
          AND a.status IN ('ROUTED_TO_CLUSTER', 'ASSIGNED', 'STARTING', 'RUNNING')
    ) AS queue_depth
FROM clusters c
LEFT JOIN worker_capacity wc ON wc.cluster_id = c.id
ORDER BY c.region, wc.worker_id
