UPDATE workers
SET status = :status,
    last_seen_at = :lastSeenAt,
    last_status_change_at = :lastStatusChangeAt,
    updated_at = :updatedAt
WHERE id = :workerId
  AND status <> :status
