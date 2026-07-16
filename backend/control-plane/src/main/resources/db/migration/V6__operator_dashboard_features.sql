ALTER TABLE users ADD COLUMN operator BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE user_settings ADD COLUMN theme TEXT NOT NULL DEFAULT 'system';
ALTER TABLE user_settings ADD CONSTRAINT user_settings_theme_check CHECK (theme IN ('light','dark','system'));
ALTER TABLE workers ADD COLUMN worker_session_id UUID;

CREATE TABLE operator_operations (
    id UUID PRIMARY KEY,
    operation_type TEXT NOT NULL,
    target_type TEXT NOT NULL,
    target_id UUID NOT NULL,
    requester_id UUID NOT NULL REFERENCES users(id),
    state TEXT NOT NULL,
    requested_at TIMESTAMPTZ NOT NULL,
    started_at TIMESTAMPTZ,
    finished_at TIMESTAMPTZ,
    safe_result TEXT,
    baseline_worker_session_id UUID,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK (state IN ('REQUESTED','RUNNING','SUCCEEDED','FAILED')),
    CHECK (length(coalesce(safe_result,'')) <= 500)
);
CREATE INDEX operator_operations_requester_idx ON operator_operations(requester_id, requested_at DESC);
CREATE INDEX operator_operations_target_idx ON operator_operations(target_type, target_id, requested_at DESC);

CREATE TABLE notifications (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    source_event_id UUID NOT NULL,
    job_id UUID REFERENCES jobs(id) ON DELETE CASCADE,
    category TEXT NOT NULL,
    title TEXT NOT NULL,
    message TEXT NOT NULL,
    read_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (user_id, source_event_id, category),
    CHECK (category IN ('SUCCEEDED','FAILED','RETRYING','CANCELLED','OPERATOR')),
    CHECK (length(title) <= 120),
    CHECK (length(message) <= 500)
);
CREATE INDEX notifications_user_unread_idx ON notifications(user_id, created_at DESC) WHERE read_at IS NULL;

CREATE TABLE notification_preferences (
    user_id UUID PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    succeeded BOOLEAN NOT NULL DEFAULT TRUE,
    failed BOOLEAN NOT NULL DEFAULT TRUE,
    retrying BOOLEAN NOT NULL DEFAULT TRUE,
    cancelled BOOLEAN NOT NULL DEFAULT TRUE,
    operator_operations BOOLEAN NOT NULL DEFAULT TRUE,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
INSERT INTO notification_preferences(user_id) SELECT id FROM users ON CONFLICT DO NOTHING;

CREATE TABLE scheduler_policy_config (
    singleton BOOLEAN PRIMARY KEY DEFAULT TRUE CHECK (singleton),
    revision BIGINT NOT NULL DEFAULT 1,
    job_policy TEXT NOT NULL,
    cluster_policy TEXT NOT NULL,
    local_policy TEXT NOT NULL,
    updated_by UUID REFERENCES users(id),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
INSERT INTO scheduler_policy_config(singleton, job_policy, cluster_policy, local_policy)
VALUES (TRUE, 'fifo', 'best-fit', 'least-loaded');

CREATE TABLE metric_samples (
    id BIGSERIAL PRIMARY KEY,
    scope_type TEXT NOT NULL,
    scope_id UUID NOT NULL,
    metric TEXT NOT NULL,
    value DOUBLE PRECISION NOT NULL,
    sampled_at TIMESTAMPTZ NOT NULL,
    CHECK (scope_type IN ('cluster','worker')),
    CHECK (metric IN ('cpu_used','memory_used_mb','queue_depth','running_attempts')),
    UNIQUE (scope_type, scope_id, metric, sampled_at)
);
CREATE INDEX metric_samples_range_idx ON metric_samples(scope_type, scope_id, metric, sampled_at DESC);
