ALTER TABLE workers ADD COLUMN IF NOT EXISTS display_label TEXT NOT NULL DEFAULT '';

ALTER TABLE metric_samples DROP CONSTRAINT IF EXISTS metric_samples_metric_check;
ALTER TABLE metric_samples ADD CONSTRAINT metric_samples_metric_check CHECK (
    metric IN (
        'cpu_used', 'memory_used_mb', 'queue_depth', 'running_attempts',
        'cpu_allocated', 'memory_allocated_mb', 'cpu_physical_percent',
        'memory_physical_mb', 'heartbeat_age_seconds'
    )
);

CREATE TABLE metric_rollups (
    scope_type TEXT NOT NULL,
    scope_id UUID NOT NULL,
    metric TEXT NOT NULL,
    bucket_at TIMESTAMPTZ NOT NULL,
    average_value DOUBLE PRECISION NOT NULL,
    minimum_value DOUBLE PRECISION NOT NULL,
    maximum_value DOUBLE PRECISION NOT NULL,
    sample_count INTEGER NOT NULL,
    PRIMARY KEY (scope_type, scope_id, metric, bucket_at),
    CHECK (scope_type IN ('cluster', 'worker')),
    CHECK (sample_count > 0)
);

CREATE INDEX metric_rollups_range_idx
    ON metric_rollups(scope_type, scope_id, metric, bucket_at DESC);

CREATE INDEX cluster_configuration_activity_worker_created_idx
    ON cluster_configuration_activity(worker_id, created_at DESC)
    WHERE worker_id IS NOT NULL;
