package com.pulsegrid.controlplane.cluster;

import com.pulsegrid.common.domain.ClusterStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;

@Service
public class ClusterQueryService implements ClusterReader {
    private final JdbcTemplate jdbcTemplate;

    public ClusterQueryService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public List<ClusterView> list() {
        return jdbcTemplate.query("""
                SELECT id, name, region, status, total_cpu, total_memory_mb, total_vram_mb,
                       last_capacity_report_at
                FROM clusters
                ORDER BY region, name
                """,
                (resultSet, rowNumber) -> new ClusterView(
                        resultSet.getObject("id", UUID.class),
                        resultSet.getString("name"),
                        resultSet.getString("region"),
                        ClusterStatus.valueOf(resultSet.getString("status")),
                        resultSet.getObject("total_cpu", Integer.class),
                        resultSet.getObject("total_memory_mb", Integer.class),
                        resultSet.getObject("total_vram_mb", Integer.class),
                        instant(resultSet.getTimestamp("last_capacity_report_at"))
                )
        );
    }

    private java.time.Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
