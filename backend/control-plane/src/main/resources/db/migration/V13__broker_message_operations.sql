CREATE TABLE broker_message_operations (
    id UUID PRIMARY KEY,
    actor_id UUID REFERENCES users(id),
    operation_type TEXT NOT NULL,
    source_queue TEXT NOT NULL,
    destination_queue TEXT,
    message_id TEXT NOT NULL,
    correlation_id TEXT,
    outcome TEXT NOT NULL,
    detail TEXT NOT NULL DEFAULT '',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX broker_message_operations_message_created_idx
    ON broker_message_operations(message_id, created_at DESC);
