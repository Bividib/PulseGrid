package com.pulsegrid.controlplane.cluster.registry;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;

@Repository
public class WorkerStatusStore {
    private final JdbcTemplate jdbcTemplate;

    public WorkerStatusStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void persistTransition(WorkerSnapshot snapshot) {
        jdbcTemplate.update("""
                UPDATE workers
                SET status = ?,
                    last_seen_at = ?,
                    last_status_change_at = ?,
                    updated_at = ?
                WHERE id = ?
                  AND status <> ?
                """,
                snapshot.status().name(),
                Timestamp.from(snapshot.receivedAt()),
                Timestamp.from(snapshot.receivedAt()),
                Timestamp.from(snapshot.receivedAt()),
                snapshot.workerId(),
                snapshot.status().name()
        );
    }
}
