package com.pulsegrid.controlplane.cluster;

import com.pulsegrid.common.domain.ClusterStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import com.pulsegrid.controlplane.persistence.JsonbMapper;
import org.springframework.beans.factory.annotation.Value;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class ClusterQueryService implements ClusterReader {
    private final JdbcTemplate jdbcTemplate;
    private final JsonbMapper jsonb;
    private final long ttlSeconds;

    public ClusterQueryService(JdbcTemplate jdbcTemplate, JsonbMapper jsonb,
            @Value("${pulsegrid.scheduler.cluster-capacity-ttl-seconds:30}") long ttlSeconds) {
        this.jdbcTemplate = jdbcTemplate;
        this.jsonb=jsonb; this.ttlSeconds=ttlSeconds;
    }

    @Override
    public List<ClusterView> list() {
        return jdbcTemplate.query("""
                SELECT c.id, c.name, c.region, c.status, c.total_cpu, c.total_memory_mb, c.total_vram_mb,
                       c.capacity_snapshot::text, c.last_capacity_report_at, c.tags::text,
                       (SELECT count(*) FROM workers w WHERE w.cluster_id=c.id) worker_count
                FROM clusters
                c
                ORDER BY region, name
                """,
                (resultSet, rowNumber) -> map(resultSet)
        );
    }

    @Override public ClusterView get(UUID id) { return jdbcTemplate.query("""
            SELECT c.id,c.name,c.region,c.status,c.total_cpu,c.total_memory_mb,c.total_vram_mb,c.capacity_snapshot::text,
              c.last_capacity_report_at,c.tags::text,(SELECT count(*) FROM workers w WHERE w.cluster_id=c.id) worker_count
            FROM clusters c WHERE c.id=?
            """, (rs,row)->map(rs),id).stream().findFirst().orElseThrow(()->new java.util.NoSuchElementException("Cluster "+id+" was not found.")); }

    private ClusterView map(java.sql.ResultSet rs) throws java.sql.SQLException {
        var capacity=jsonb.readMap(rs.getString("capacity_snapshot"));
        Instant report=instant(rs.getTimestamp("last_capacity_report_at"));
        return new ClusterView(rs.getObject("id",UUID.class),rs.getString("name"),rs.getString("region"),ClusterStatus.valueOf(rs.getString("status")),
                rs.getObject("total_cpu",Integer.class),rs.getObject("total_memory_mb",Integer.class),rs.getObject("total_vram_mb",Integer.class),
                integer(capacity,"available_cpu"),integer(capacity,"available_memory_mb"),integer(capacity,"available_vram_mb"),
                integer(capacity,"worker_total_cpu"),integer(capacity,"worker_total_memory_mb"),integer(capacity,"worker_total_vram_mb"),
                value(capacity,"queue_depth"),value(capacity,"healthy_workers"),value(capacity,"running_attempts"),rs.getInt("worker_count"),
                report,report==null||report.plusSeconds(ttlSeconds).isBefore(java.time.Instant.now()),jsonb.readStringMap(rs.getString("tags")));
    }
    private Integer integer(java.util.Map<String,Object> m,String key){ Object v=m.get(key); return v instanceof Number n?n.intValue():null; }
    private int value(java.util.Map<String,Object> m,String key){ Integer v=integer(m,key); return v==null?0:v; }

    private java.time.Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
