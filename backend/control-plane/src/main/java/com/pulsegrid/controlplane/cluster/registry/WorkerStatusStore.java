package com.pulsegrid.controlplane.cluster.registry;

import com.pulsegrid.controlplane.persistence.SqlLoader;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;

@Repository
public class WorkerStatusStore implements WorkerStatusWriter {
    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final SqlLoader sqlLoader;

    public WorkerStatusStore(NamedParameterJdbcTemplate jdbcTemplate, SqlLoader sqlLoader) {
        this.jdbcTemplate = jdbcTemplate;
        this.sqlLoader = sqlLoader;
    }

    @Override
    public void persistTransition(WorkerSnapshot snapshot) {
        Timestamp receivedAt = Timestamp.from(snapshot.receivedAt());
        jdbcTemplate.update(
                sqlLoader.load("workers/persist-status-transition.sql"),
                new MapSqlParameterSource()
                        .addValue("status", snapshot.status().name())
                        .addValue("lastSeenAt", receivedAt)
                        .addValue("lastStatusChangeAt", receivedAt)
                        .addValue("updatedAt", receivedAt)
                        .addValue("workerId", snapshot.workerId())
        );
    }
}
