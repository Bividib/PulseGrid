package com.pulsegrid.controlplane.cluster.registry;

import com.pulsegrid.controlplane.persistence.SqlLoader;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;

@Repository
public class WorkerStatusStore implements WorkerStatusWriter {
    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final SqlLoader sqlLoader;
    private final Clock clock;

    public WorkerStatusStore(NamedParameterJdbcTemplate jdbcTemplate, SqlLoader sqlLoader, Clock clock) {
        this.jdbcTemplate = jdbcTemplate;
        this.sqlLoader = sqlLoader;
        this.clock = clock;
    }

    @Override
    public void persistTransition(WorkerSnapshot snapshot) {
        Timestamp receivedAt = Timestamp.from(snapshot.receivedAt());
        Instant transitionAt = clock.instant();
        jdbcTemplate.update(
                sqlLoader.load("workers/persist-status-transition.sql"),
                new MapSqlParameterSource()
                        .addValue("status", snapshot.status().name())
                        .addValue("lastSeenAt", receivedAt)
                        .addValue("lastStatusChangeAt", Timestamp.from(transitionAt))
                        .addValue("updatedAt", Timestamp.from(transitionAt))
                        .addValue("workerId", snapshot.workerId())
        );
    }
}
