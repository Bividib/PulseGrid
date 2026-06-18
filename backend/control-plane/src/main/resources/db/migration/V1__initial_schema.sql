CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE users (
    id UUID PRIMARY KEY,
    username TEXT UNIQUE NOT NULL,
    email TEXT UNIQUE NOT NULL,
    password_hash TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE clusters (
    id UUID PRIMARY KEY,
    name TEXT NOT NULL,
    region TEXT UNIQUE NOT NULL,
    status TEXT NOT NULL,
    total_cpu INTEGER,
    total_memory_mb INTEGER,
    total_vram_mb INTEGER,
    capacity_snapshot JSONB,
    last_capacity_report_at TIMESTAMPTZ,
    tags JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE workers (
    id UUID PRIMARY KEY,
    cluster_id UUID NOT NULL REFERENCES clusters(id),
    name TEXT NOT NULL,
    status TEXT NOT NULL,
    total_cpu INTEGER NOT NULL,
    total_memory_mb INTEGER NOT NULL,
    total_vram_mb INTEGER,
    tags JSONB NOT NULL DEFAULT '{}'::jsonb,
    last_seen_at TIMESTAMPTZ,
    last_status_change_at TIMESTAMPTZ,
    drain_requested BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE job_submissions (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id),
    name TEXT NOT NULL,
    image TEXT NOT NULL,
    command TEXT NOT NULL,
    environment JSONB NOT NULL DEFAULT '{}'::jsonb,
    preferred_region TEXT,
    region_mode TEXT NOT NULL,
    requested_cpu INTEGER NOT NULL,
    requested_memory_mb INTEGER NOT NULL,
    requested_vram_mb INTEGER,
    priority INTEGER NOT NULL DEFAULT 0,
    timeout_seconds INTEGER NOT NULL,
    max_retries INTEGER NOT NULL DEFAULT 0,
    estimated_runtime_seconds INTEGER,
    scheduled_for TIMESTAMPTZ,
    tags JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE jobs (
    id UUID PRIMARY KEY,
    submission_id UUID NOT NULL REFERENCES job_submissions(id),
    status TEXT NOT NULL,
    current_attempt_id UUID,
    retry_count INTEGER NOT NULL DEFAULT 0,
    queued_at TIMESTAMPTZ,
    routed_at TIMESTAMPTZ,
    started_at TIMESTAMPTZ,
    finished_at TIMESTAMPTZ,
    last_error TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE job_attempts (
    id UUID PRIMARY KEY,
    job_id UUID NOT NULL REFERENCES jobs(id),
    attempt_number INTEGER NOT NULL,
    status TEXT NOT NULL,
    cluster_id UUID REFERENCES clusters(id),
    worker_id UUID REFERENCES workers(id),
    assignment_generation INTEGER NOT NULL DEFAULT 0,
    fencing_token TEXT,
    lease_expires_at TIMESTAMPTZ,
    container_id TEXT,
    stdout_path TEXT,
    stderr_path TEXT,
    started_at TIMESTAMPTZ,
    finished_at TIMESTAMPTZ,
    exit_code INTEGER,
    failure_reason TEXT,
    peak_memory_mb INTEGER,
    peak_vram_mb INTEGER,
    elapsed_seconds DOUBLE PRECISION,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE resource_allocations (
    id UUID PRIMARY KEY,
    job_attempt_id UUID NOT NULL REFERENCES job_attempts(id),
    cpu_reserved INTEGER NOT NULL,
    memory_mb_reserved INTEGER NOT NULL,
    vram_mb_reserved INTEGER,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    released_at TIMESTAMPTZ
);

CREATE TABLE job_events (
    id UUID PRIMARY KEY,
    job_id UUID NOT NULL REFERENCES jobs(id),
    job_attempt_id UUID REFERENCES job_attempts(id),
    event_type TEXT NOT NULL,
    payload JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE outbox_events (
    id UUID PRIMARY KEY,
    aggregate_type TEXT NOT NULL,
    aggregate_id UUID NOT NULL,
    event_type TEXT NOT NULL,
    topic TEXT NOT NULL,
    payload JSONB NOT NULL,
    status TEXT NOT NULL,
    publish_attempts INTEGER NOT NULL DEFAULT 0,
    available_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    published_at TIMESTAMPTZ,
    last_error TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

ALTER TABLE jobs
    ADD CONSTRAINT jobs_current_attempt_fk FOREIGN KEY (current_attempt_id) REFERENCES job_attempts(id);

CREATE UNIQUE INDEX unique_attempt_number_per_job ON job_attempts(job_id, attempt_number);
CREATE UNIQUE INDEX one_active_attempt_per_job
    ON job_attempts(job_id)
    WHERE status IN ('ROUTED_TO_CLUSTER', 'ASSIGNED', 'STARTING', 'RUNNING');
CREATE UNIQUE INDEX unique_worker_name_per_cluster ON workers(cluster_id, name);
CREATE UNIQUE INDEX one_active_allocation_per_attempt
    ON resource_allocations(job_attempt_id)
    WHERE active = TRUE;

CREATE INDEX jobs_status_queued_at_idx ON jobs(status, queued_at);
CREATE INDEX jobs_status_retry_count_idx ON jobs(status, retry_count);
CREATE INDEX jobs_current_attempt_id_idx ON jobs(current_attempt_id);
CREATE INDEX job_attempts_worker_status_idx ON job_attempts(worker_id, status);
CREATE INDEX job_attempts_cluster_status_idx ON job_attempts(cluster_id, status);
CREATE INDEX job_attempts_lease_expires_at_idx ON job_attempts(lease_expires_at);
CREATE INDEX workers_cluster_status_idx ON workers(cluster_id, status);
CREATE INDEX workers_cluster_last_seen_idx ON workers(cluster_id, last_seen_at);
CREATE INDEX resource_allocations_attempt_idx ON resource_allocations(job_attempt_id);
CREATE INDEX job_events_job_created_at_idx ON job_events(job_id, created_at);
CREATE INDEX outbox_events_status_available_at_idx ON outbox_events(status, available_at);

INSERT INTO users (id, username, email, password_hash)
VALUES ('00000000-0000-0000-0000-000000000001', 'local-user', 'local@pulsegrid.dev', NULL);

INSERT INTO clusters (id, name, region, status, total_cpu, total_memory_mb, total_vram_mb, tags)
VALUES
    ('10000000-0000-0000-0000-000000000001', 'Europe Local Cluster', 'eu', 'HEALTHY', 6, 6144, NULL, '{"region":"eu"}'),
    ('10000000-0000-0000-0000-000000000002', 'Americas Local Cluster', 'am', 'HEALTHY', 4, 4096, NULL, '{"region":"am"}');

INSERT INTO workers (id, cluster_id, name, status, total_cpu, total_memory_mb, total_vram_mb, tags)
VALUES
    ('20000000-0000-0000-0000-000000000001', '10000000-0000-0000-0000-000000000001', 'worker-eu-a', 'REGISTERED', 2, 2048, NULL, '{"tier":"small","region":"eu"}'),
    ('20000000-0000-0000-0000-000000000002', '10000000-0000-0000-0000-000000000001', 'worker-eu-b', 'REGISTERED', 2, 2048, NULL, '{"tier":"small","region":"eu"}'),
    ('20000000-0000-0000-0000-000000000003', '10000000-0000-0000-0000-000000000001', 'worker-eu-c', 'REGISTERED', 2, 2048, NULL, '{"tier":"small","region":"eu"}'),
    ('20000000-0000-0000-0000-000000000004', '10000000-0000-0000-0000-000000000002', 'worker-am-a', 'REGISTERED', 2, 2048, NULL, '{"tier":"small","region":"am"}'),
    ('20000000-0000-0000-0000-000000000005', '10000000-0000-0000-0000-000000000002', 'worker-am-b', 'REGISTERED', 2, 2048, NULL, '{"tier":"small","region":"am"}');

