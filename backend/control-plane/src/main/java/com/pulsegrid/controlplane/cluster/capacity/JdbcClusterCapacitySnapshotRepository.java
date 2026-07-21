package com.pulsegrid.controlplane.cluster.capacity;

import com.pulsegrid.controlplane.persistence.JsonbMapper;
import com.pulsegrid.controlplane.persistence.SqlLoader;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Repository
public class JdbcClusterCapacitySnapshotRepository implements ClusterCapacitySnapshotRepository {
    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final JsonbMapper jsonbMapper;
    private final SqlLoader sqlLoader;

    public JdbcClusterCapacitySnapshotRepository(
            NamedParameterJdbcTemplate jdbcTemplate,
            JsonbMapper jsonbMapper,
            SqlLoader sqlLoader
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.jsonbMapper = jsonbMapper;
        this.sqlLoader = sqlLoader;
    }

    @Override
    public List<UUID> findClusterIds() {
        return jdbcTemplate.queryForList(
                sqlLoader.load("capacity/find-cluster-ids.sql"),
                new MapSqlParameterSource(),
                UUID.class
        );
    }

    @Override
    public ClusterCapacityLoad load(UUID clusterId) {
        return jdbcTemplate.queryForObject(
                sqlLoader.load("capacity/load-cluster-load.sql"),
                new MapSqlParameterSource("clusterId", clusterId),
                (resultSet, rowNumber) -> new ClusterCapacityLoad(
                        resultSet.getInt("reserved_cpu"),
                        resultSet.getInt("reserved_memory_mb"),
                        resultSet.getInt("reserved_vram_mb"),
                        resultSet.getInt("running_attempts"),
                        resultSet.getInt("queue_depth")
                )
        );
    }

    @Override
    public void persist(ClusterCapacitySnapshot snapshot, Instant reportedAt) {
        jdbcTemplate.update(
                sqlLoader.load("capacity/update-cluster-capacity-snapshot.sql"),
                new MapSqlParameterSource()
                        .addValue("clusterId", snapshot.clusterId())
                        .addValue("snapshot", jsonbMapper.toJsonb(payload(snapshot)))
                        .addValue("reportedAt", Timestamp.from(reportedAt))
        );
    }

    private Map<String, Object> payload(ClusterCapacitySnapshot snapshot) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("worker_total_cpu", snapshot.workerTotalCpu());
        payload.put("worker_total_memory_mb", snapshot.workerTotalMemoryMb());
        payload.put("worker_total_vram_mb", snapshot.workerTotalVramMb());
        payload.put("available_cpu", snapshot.availableCpu());
        payload.put("available_memory_mb", snapshot.availableMemoryMb());
        payload.put("available_vram_mb", snapshot.availableVramMb());
        payload.put("healthy_workers", snapshot.healthyWorkers());
        payload.put("running_attempts", snapshot.runningAttempts());
        payload.put("queue_depth", snapshot.queueDepth());
        return payload;
    }
}
