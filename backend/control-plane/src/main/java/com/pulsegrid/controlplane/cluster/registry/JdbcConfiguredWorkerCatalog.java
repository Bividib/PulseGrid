package com.pulsegrid.controlplane.cluster.registry;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulsegrid.common.domain.WorkerStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Map;
import java.util.UUID;

@Repository
public class JdbcConfiguredWorkerCatalog implements ConfiguredWorkerCatalog {
    private static final TypeReference<Map<String, String>> TAGS_TYPE = new TypeReference<>() {
    };

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public JdbcConfiguredWorkerCatalog(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    @Override
    public java.util.List<ConfiguredWorker> findAll() {
        return jdbcTemplate.query("""
                SELECT w.id, w.cluster_id, w.name, c.region, w.status,
                       w.total_cpu, w.total_memory_mb, w.total_vram_mb, w.tags::text
                FROM workers w
                JOIN clusters c ON c.id = w.cluster_id
                WHERE w.retired_at IS NULL
                ORDER BY c.region, w.name
                """,
                (resultSet, rowNumber) -> new ConfiguredWorker(
                        resultSet.getObject("id", UUID.class),
                        resultSet.getObject("cluster_id", UUID.class),
                        resultSet.getString("name"),
                        resultSet.getString("region"),
                        WorkerStatus.valueOf(resultSet.getString("status")),
                        resultSet.getInt("total_cpu"),
                        resultSet.getInt("total_memory_mb"),
                        resultSet.getObject("total_vram_mb", Integer.class),
                        readTags(resultSet.getString("tags"))
                )
        );
    }

    private Map<String, String> readTags(String json) {
        try {
            return objectMapper.readValue(json, TAGS_TYPE);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to read configured worker tags.", ex);
        }
    }
}
