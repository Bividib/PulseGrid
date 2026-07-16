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
    public void persistHeartbeat(WorkerSnapshot snapshot, boolean statusChanged) {
        Timestamp receivedAt = Timestamp.from(snapshot.receivedAt());
        Instant updatedAt = clock.instant();
        jdbcTemplate.update(
                sqlLoader.load("workers/persist-status-transition.sql"),
                new MapSqlParameterSource()
                        .addValue("status", snapshot.status().name())
                        .addValue("workerSessionId", snapshot.workerSessionId())
                        .addValue("lastSeenAt", receivedAt)
                        .addValue("statusChanged", statusChanged)
                        .addValue("lastStatusChangeAt", Timestamp.from(updatedAt))
                        .addValue("updatedAt", Timestamp.from(updatedAt))
                        .addValue("workerId", snapshot.workerId())
        );
    }
}
