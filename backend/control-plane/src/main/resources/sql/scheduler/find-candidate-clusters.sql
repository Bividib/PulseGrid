SELECT
    c.id, c.name, c.region, c.status, c.total_cpu, c.total_memory_mb, c.total_vram_mb,
    c.capacity_snapshot::text, c.last_capacity_report_at, c.tags::text,
    (
        SELECT COUNT(*)
        FROM job_attempts a
        WHERE a.cluster_id = c.id
          AND a.status IN ('ROUTED_TO_CLUSTER', 'ASSIGNED', 'STARTING', 'RUNNING')
    ) AS queue_depth
FROM clusters c
ORDER BY c.region
