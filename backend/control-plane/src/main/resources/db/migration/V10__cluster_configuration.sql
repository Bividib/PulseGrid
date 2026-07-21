ALTER TABLE clusters ADD COLUMN IF NOT EXISTS description TEXT NOT NULL DEFAULT '';
ALTER TABLE workers ADD COLUMN IF NOT EXISTS notes TEXT NOT NULL DEFAULT '';
ALTER TABLE workers ADD COLUMN IF NOT EXISTS routing_enabled BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE workers ADD COLUMN IF NOT EXISTS retired_at TIMESTAMPTZ;

CREATE TABLE cluster_configuration_activity (
    id UUID PRIMARY KEY,
    cluster_id UUID NOT NULL REFERENCES clusters(id),
    worker_id UUID,
    activity_type TEXT NOT NULL,
    description TEXT NOT NULL,
    actor_id UUID REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX cluster_configuration_activity_cluster_created_idx
    ON cluster_configuration_activity(cluster_id, created_at DESC);

UPDATE clusters
SET description = CASE region
    WHEN 'eu' THEN 'Primary local cluster for workloads in the European region.'
    WHEN 'am' THEN 'Primary local cluster for workloads in the Americas region.'
    ELSE description
END
WHERE description = '';

INSERT INTO cluster_configuration_activity
    (id, cluster_id, activity_type, description, actor_id, created_at)
SELECT gen_random_uuid(), id, 'CLUSTER_CREATED', 'Cluster created',
       '00000000-0000-0000-0000-000000000001', created_at
FROM clusters;
