UPDATE workers
SET status = CASE
        WHEN EXISTS (
            SELECT 1
            FROM administrative_operations operation
            WHERE operation.operation_type = 'WORKER_RESTART'
              AND operation.state = 'RUNNING'
              AND operation.target_id = :workerId
              AND operation.baseline_worker_session_id IS NOT DISTINCT FROM :workerSessionId
        ) THEN 'DRAINING'
        ELSE :status
    END,
    worker_session_id = :workerSessionId,
    last_seen_at = :lastSeenAt,
    last_status_change_at = CASE
        WHEN :statusChanged THEN :lastStatusChangeAt
        ELSE last_status_change_at
    END,
    updated_at = :updatedAt
WHERE id = :workerId
