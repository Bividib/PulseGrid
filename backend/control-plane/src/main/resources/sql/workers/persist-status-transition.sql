UPDATE workers
SET status = :status,
    worker_session_id = :workerSessionId,
    last_seen_at = :lastSeenAt,
    last_status_change_at = CASE
        WHEN :statusChanged THEN :lastStatusChangeAt
        ELSE last_status_change_at
    END,
    updated_at = :updatedAt
WHERE id = :workerId
