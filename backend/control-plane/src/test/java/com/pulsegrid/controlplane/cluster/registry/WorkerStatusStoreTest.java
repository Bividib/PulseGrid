package com.pulsegrid.controlplane.cluster.registry;

import com.pulsegrid.common.domain.WorkerStatus;
import com.pulsegrid.controlplane.persistence.SqlLoader;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class WorkerStatusStoreTest {
    private static final Instant HEARTBEAT_RECEIVED_AT = Instant.parse("2026-06-20T12:00:00Z");
    private static final Instant TRANSITION_AT = Instant.parse("2026-06-20T12:00:15Z");

    private final NamedParameterJdbcTemplate jdbcTemplate = mock(NamedParameterJdbcTemplate.class);
    private final WorkerStatusStore store = new WorkerStatusStore(
            jdbcTemplate,
            new SqlLoader(new DefaultResourceLoader()),
            Clock.fixed(TRANSITION_AT, ZoneOffset.UTC)
    );

    @Test
    void acceptedHeartbeatUpdatesLivenessAndOptionalTransitionTimestamp() {
        store.persistHeartbeat(snapshot(), true);

        ArgumentCaptor<SqlParameterSource> params = ArgumentCaptor.forClass(SqlParameterSource.class);
        verify(jdbcTemplate).update(anyString(), params.capture());

        MapSqlParameterSource values = (MapSqlParameterSource) params.getValue();
        assertThat(values.getValue("lastSeenAt")).isEqualTo(Timestamp.from(HEARTBEAT_RECEIVED_AT));
        assertThat(values.getValue("statusChanged")).isEqualTo(true);
        assertThat(values.getValue("lastStatusChangeAt")).isEqualTo(Timestamp.from(TRANSITION_AT));
        assertThat(values.getValue("updatedAt")).isEqualTo(Timestamp.from(TRANSITION_AT));
    }

    private WorkerSnapshot snapshot() {
        return new WorkerSnapshot(
                UUID.fromString("20000000-0000-0000-0000-000000000001"),
                UUID.fromString("30000000-0000-0000-0000-000000000001"),
                UUID.fromString("10000000-0000-0000-0000-000000000001"),
                "worker-eu-a",
                "eu",
                1,
                WorkerStatus.SUSPECT,
                2,
                2048,
                null,
                2,
                2048,
                null,
                null,
                Map.of("tier", "small"),
                HEARTBEAT_RECEIVED_AT.minusSeconds(1),
                HEARTBEAT_RECEIVED_AT
        );
    }
}
