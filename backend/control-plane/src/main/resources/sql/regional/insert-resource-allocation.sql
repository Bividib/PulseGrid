INSERT INTO resource_allocations (
    id,
    job_attempt_id,
    cpu_reserved,
    memory_mb_reserved,
    vram_mb_reserved,
    active,
    created_at
)
VALUES (
    :allocationId,
    :attemptId,
    :cpuReserved,
    :memoryMbReserved,
    :vramMbReserved,
    TRUE,
    :createdAt
)
