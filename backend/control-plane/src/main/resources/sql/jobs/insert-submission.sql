INSERT INTO job_submissions (
    id, user_id, name, image, command, environment, preferred_region, region_mode,
    requested_cpu, requested_memory_mb, requested_vram_mb, priority, timeout_seconds,
    max_retries, estimated_runtime_seconds, scheduled_for, deadline_at, tags, created_at
) VALUES (
    :submissionId, :userId, :name, :image, :command, :environment, :preferredRegion, :regionMode,
    :requestedCpu, :requestedMemoryMb, :requestedVramMb, :priority, :timeoutSeconds,
    :maxRetries, :estimatedRuntimeSeconds, :scheduledFor, :deadlineAt, :tags, :createdAt
)
