package com.pulsegrid.controlplane.admission;

import com.pulsegrid.common.resources.ResourceProfile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public class JdbcClusterCapacityCatalog implements ClusterCapacityCatalog {
    private final JdbcTemplate jdbcTemplate;

    public JdbcClusterCapacityCatalog(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public List<ClusterCapacity> findAll() {
        return jdbcTemplate.query("""
                SELECT region, status, total_cpu, total_memory_mb, total_vram_mb
                FROM clusters
                ORDER BY region
                """,
                (resultSet, rowNumber) -> new ClusterCapacity(
                        resultSet.getString("region"),
                        resultSet.getString("status"),
                        new ResourceProfile(
                                resultSet.getObject("total_cpu", Integer.class),
                                resultSet.getObject("total_memory_mb", Integer.class),
                                resultSet.getObject("total_vram_mb", Integer.class)
                        )
                )
        );
    }
}
