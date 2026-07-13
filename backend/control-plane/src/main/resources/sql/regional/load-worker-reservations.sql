SELECT
    COALESCE(SUM(ra.cpu_reserved), 0)::integer AS cpu_reserved,
    COALESCE(SUM(ra.memory_mb_reserved), 0)::integer AS memory_mb_reserved,
    COALESCE(SUM(COALESCE(ra.vram_mb_reserved, 0)), 0)::integer AS vram_mb_reserved
FROM resource_allocations ra
JOIN job_attempts a ON a.id = ra.job_attempt_id
WHERE ra.active = TRUE
  AND a.worker_id = :workerId
