UPDATE clusters
SET capacity_snapshot = :snapshot,
    last_capacity_report_at = :reportedAt,
    updated_at = :reportedAt
WHERE id = :clusterId
