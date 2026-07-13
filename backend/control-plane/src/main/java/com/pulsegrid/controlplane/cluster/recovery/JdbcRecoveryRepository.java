package com.pulsegrid.controlplane.cluster.recovery;

import com.pulsegrid.controlplane.persistence.SqlLoader;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
public class JdbcRecoveryRepository implements RecoveryRepository {
    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final SqlLoader sqlLoader;

    public JdbcRecoveryRepository(NamedParameterJdbcTemplate jdbcTemplate, SqlLoader sqlLoader) {
        this.jdbcTemplate = jdbcTemplate;
        this.sqlLoader = sqlLoader;
    }

    @Override
    public List<UUID> findExpiredActiveAttempts(Instant now, int limit) {
        return jdbcTemplate.query(
                sqlLoader.load("recovery/find-expired-active-attempts.sql"),
                new MapSqlParameterSource()
                        .addValue("now", Timestamp.from(now))
                        .addValue("limit", limit),
                (resultSet, rowNumber) -> resultSet.getObject("attempt_id", UUID.class)
        );
    }
}
