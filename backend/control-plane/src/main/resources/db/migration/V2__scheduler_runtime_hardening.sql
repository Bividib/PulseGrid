ALTER TABLE jobs
    ADD COLUMN next_retry_at TIMESTAMPTZ;

ALTER TABLE job_attempts
    ADD COLUMN artifact_dir TEXT;

ALTER TABLE job_submissions
    ADD CONSTRAINT job_submissions_region_mode_check
        CHECK (region_mode IN ('ANY', 'PREFER', 'REQUIRE')),
    ADD CONSTRAINT job_submissions_region_requirement_check
        CHECK (region_mode <> 'REQUIRE' OR preferred_region IS NOT NULL),
    ADD CONSTRAINT job_submissions_cpu_check
        CHECK (requested_cpu > 0),
    ADD CONSTRAINT job_submissions_memory_check
        CHECK (requested_memory_mb > 0),
    ADD CONSTRAINT job_submissions_vram_check
        CHECK (requested_vram_mb IS NULL OR requested_vram_mb >= 0),
    ADD CONSTRAINT job_submissions_priority_check
        CHECK (priority BETWEEN 0 AND 10),
    ADD CONSTRAINT job_submissions_timeout_check
        CHECK (timeout_seconds > 0),
    ADD CONSTRAINT job_submissions_retries_check
        CHECK (max_retries >= 0),
    ADD CONSTRAINT job_submissions_estimated_runtime_check
        CHECK (estimated_runtime_seconds IS NULL OR estimated_runtime_seconds > 0);

ALTER TABLE jobs
    ADD CONSTRAINT jobs_status_check
        CHECK (status IN (
            'CREATED', 'QUEUED', 'ROUTED', 'SCHEDULED', 'STARTING', 'RUNNING',
            'SUCCEEDED', 'FAILED', 'RETRYING', 'CANCEL_REQUESTED', 'CANCELLED',
            'TIMED_OUT', 'DEAD_LETTER'
        )),
    ADD CONSTRAINT jobs_retry_count_check
        CHECK (retry_count >= 0);

ALTER TABLE job_attempts
    ADD CONSTRAINT job_attempts_status_check
        CHECK (status IN (
            'CREATED', 'ROUTED_TO_CLUSTER', 'ASSIGNED', 'STARTING', 'RUNNING',
            'SUCCEEDED', 'FAILED', 'TIMED_OUT', 'CANCELLED', 'LOST'
        )),
    ADD CONSTRAINT job_attempts_number_check
        CHECK (attempt_number > 0),
    ADD CONSTRAINT job_attempts_assignment_generation_check
        CHECK (assignment_generation >= 0),
    ADD CONSTRAINT job_attempts_elapsed_seconds_check
        CHECK (elapsed_seconds IS NULL OR elapsed_seconds >= 0);

ALTER TABLE clusters
    ADD CONSTRAINT clusters_status_check
        CHECK (status IN ('HEALTHY', 'UNHEALTHY', 'DRAINING', 'OFFLINE')),
    ADD CONSTRAINT clusters_cpu_check
        CHECK (total_cpu IS NULL OR total_cpu >= 0),
    ADD CONSTRAINT clusters_memory_check
        CHECK (total_memory_mb IS NULL OR total_memory_mb >= 0),
    ADD CONSTRAINT clusters_vram_check
        CHECK (total_vram_mb IS NULL OR total_vram_mb >= 0);

ALTER TABLE workers
    ADD CONSTRAINT workers_status_check
        CHECK (status IN ('REGISTERED', 'HEALTHY', 'SUSPECT', 'UNHEALTHY', 'DRAINING', 'OFFLINE')),
    ADD CONSTRAINT workers_cpu_check
        CHECK (total_cpu > 0),
    ADD CONSTRAINT workers_memory_check
        CHECK (total_memory_mb > 0),
    ADD CONSTRAINT workers_vram_check
        CHECK (total_vram_mb IS NULL OR total_vram_mb >= 0);

ALTER TABLE resource_allocations
    ADD CONSTRAINT resource_allocations_cpu_check
        CHECK (cpu_reserved > 0),
    ADD CONSTRAINT resource_allocations_memory_check
        CHECK (memory_mb_reserved > 0),
    ADD CONSTRAINT resource_allocations_vram_check
        CHECK (vram_mb_reserved IS NULL OR vram_mb_reserved >= 0),
    ADD CONSTRAINT resource_allocations_release_check
        CHECK (
            (active AND released_at IS NULL)
            OR
            (NOT active AND released_at IS NOT NULL)
        );

ALTER TABLE outbox_events
    ADD CONSTRAINT outbox_events_status_check
        CHECK (status IN ('PENDING', 'PUBLISHED', 'FAILED', 'DEAD_LETTER')),
    ADD CONSTRAINT outbox_events_publish_attempts_check
        CHECK (publish_attempts >= 0);

CREATE INDEX jobs_retry_due_idx
    ON jobs(status, next_retry_at)
    WHERE status = 'RETRYING';

CREATE INDEX job_submissions_preferred_region_idx
    ON job_submissions(preferred_region)
    WHERE preferred_region IS NOT NULL;

CREATE INDEX job_submissions_scheduled_for_idx
    ON job_submissions(scheduled_for)
    WHERE scheduled_for IS NOT NULL;

CREATE INDEX active_resource_allocations_idx
    ON resource_allocations(job_attempt_id)
    WHERE active = TRUE;

UPDATE clusters
SET capacity_snapshot = CASE region
        WHEN 'eu' THEN '{
            "available_cpu": 6,
            "available_memory_mb": 6144,
            "available_vram_mb": null,
            "healthy_workers": 3,
            "running_attempts": 0,
            "queue_depth": 0
        }'::jsonb
        WHEN 'am' THEN '{
            "available_cpu": 4,
            "available_memory_mb": 4096,
            "available_vram_mb": null,
            "healthy_workers": 2,
            "running_attempts": 0,
            "queue_depth": 0
        }'::jsonb
        ELSE capacity_snapshot
    END,
    last_capacity_report_at = now()
WHERE region IN ('eu', 'am');
