package com.pulsegrid.controlplane.cluster.capacity;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulsegrid.controlplane.persistence.JsonbMapper;
import com.pulsegrid.controlplane.persistence.SqlLoader;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.postgresql.util.PGobject;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class JdbcClusterCapacitySnapshotRepositoryTest {
    private static final UUID CLUSTER_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final Instant NOW = Instant.parse("2026-06-20T12:00:00Z");

    private final NamedParameterJdbcTemplate jdbcTemplate = mock(NamedParameterJdbcTemplate.class);
    private final JdbcClusterCapacitySnapshotRepository repository = new JdbcClusterCapacitySnapshotRepository(
            jdbcTemplate,
            new JsonbMapper(new ObjectMapper().findAndRegisterModules()),
            new SqlLoader(new DefaultResourceLoader())
    );

    @Test
    void persistWritesSchedulerCapacityShape() throws Exception {
        repository.persist(
                new ClusterCapacitySnapshot(CLUSTER_ID, "eu", 4, 4096, null, 3, 3584, null, 2, 1, 2),
                NOW
        );

        ArgumentCaptor<SqlParameterSource> params = ArgumentCaptor.forClass(SqlParameterSource.class);
        verify(jdbcTemplate).update(anyString(), params.capture());

        MapSqlParameterSource values = (MapSqlParameterSource) params.getValue();
        assertThat(values.getValue("clusterId")).isEqualTo(CLUSTER_ID);
        assertThat(values.getValue("reportedAt")).isEqualTo(Timestamp.from(NOW));

        PGobject payload = (PGobject) values.getValue("snapshot");
        assertThat(payload.getValue()).contains("\"worker_total_cpu\":4");
        assertThat(payload.getValue()).contains("\"worker_total_memory_mb\":4096");
        assertThat(payload.getValue()).contains("\"available_cpu\":3");
        assertThat(payload.getValue()).contains("\"available_memory_mb\":3584");
        assertThat(payload.getValue()).contains("\"available_vram_mb\":null");
        assertThat(payload.getValue()).contains("\"healthy_workers\":2");
    }
}
