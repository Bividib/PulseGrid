package com.pulsegrid.controlplane.operator;

import com.pulsegrid.common.domain.ClusterStatus;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.NoSuchElementException;
import java.util.UUID;

@Service
public class OperatorOperationService {
    private final NamedParameterJdbcTemplate jdbc;
    private final Clock clock;

    public OperatorOperationService(NamedParameterJdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc; this.clock = clock;
    }

    @Transactional
    public OperatorOperation drainCluster(UUID requesterId, UUID clusterId) {
        String status = clusterStatus(clusterId);
        Instant now = clock.instant(); UUID operationId = UUID.randomUUID();
        int active = activeAttempts(clusterId);
        if (!ClusterStatus.DRAINING.name().equals(status)) {
            jdbc.update("UPDATE clusters SET status='DRAINING',updated_at=:now WHERE id=:id",
                    new MapSqlParameterSource().addValue("id", clusterId).addValue("now", timestamp(now)));
        }
        String state = active == 0 ? "SUCCEEDED" : "RUNNING";
        String result = active == 0 ? "Cluster is drained with no active attempts."
                : "Cluster is draining; " + active + " active attempt(s) may finish.";
        insert(operationId, "CLUSTER_DRAIN", "cluster", clusterId, requesterId, state, result, now);
        return get(operationId);
    }

    @Transactional
    public OperatorOperation resumeCluster(UUID requesterId, UUID clusterId) {
        String status = clusterStatus(clusterId); Instant now = clock.instant(); UUID operationId = UUID.randomUUID();
        if (ClusterStatus.HEALTHY.name().equals(status)) {
            insert(operationId, "CLUSTER_RESUME", "cluster", clusterId, requesterId, "SUCCEEDED", "Cluster is already eligible.", now);
            return get(operationId);
        }
        Integer fresh = jdbc.queryForObject("""
                SELECT count(*) FROM clusters c WHERE c.id=:id
                  AND c.last_capacity_report_at >= :freshAfter
                  AND EXISTS (SELECT 1 FROM workers w WHERE w.cluster_id=c.id AND w.status='HEALTHY' AND w.last_seen_at >= :freshAfter)
                """, new MapSqlParameterSource().addValue("id", clusterId).addValue("freshAfter", timestamp(now.minusSeconds(30))), Integer.class);
        if (fresh == null || fresh == 0) {
            insert(operationId, "CLUSTER_RESUME", "cluster", clusterId, requesterId, "FAILED", "Fresh capacity and a healthy worker are required before resume.", now);
            return get(operationId);
        }
        jdbc.update("UPDATE clusters SET status='HEALTHY',updated_at=:now WHERE id=:id",
                new MapSqlParameterSource().addValue("id", clusterId).addValue("now", timestamp(now)));
        insert(operationId, "CLUSTER_RESUME", "cluster", clusterId, requesterId, "SUCCEEDED", "Cluster resumed and is eligible for future placement.", now);
        return get(operationId);
    }

    public OperatorOperation get(UUID id) {
        return jdbc.query("""
                SELECT id,operation_type,target_type,target_id,requester_id,state,requested_at,started_at,finished_at,safe_result
                FROM administrative_operations WHERE id=:id
                """, new MapSqlParameterSource("id", id), (rs, row) -> new OperatorOperation(
                rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getObject(4, UUID.class),
                rs.getObject(5, UUID.class), rs.getString(6), instant(rs.getTimestamp(7)), instant(rs.getTimestamp(8)),
                instant(rs.getTimestamp(9)), rs.getString(10))).stream().findFirst()
                .orElseThrow(() -> new NoSuchElementException("Operation was not found."));
    }

    @Scheduled(fixedDelay = 2000)
    @Transactional
    public void finishDrains() {
        Instant now = clock.instant();
        jdbc.update("""
                UPDATE administrative_operations operation SET state='SUCCEEDED',finished_at=:now,updated_at=:now,
                  safe_result='Cluster drain completed with no active attempts.'
                WHERE operation.operation_type='CLUSTER_DRAIN' AND operation.state='RUNNING'
                  AND NOT EXISTS (SELECT 1 FROM job_attempts attempt
                    WHERE attempt.cluster_id=operation.target_id AND attempt.status IN ('ROUTED_TO_CLUSTER','ASSIGNED','STARTING','RUNNING'))
                """, new MapSqlParameterSource("now", timestamp(now)));
    }

    private String clusterStatus(UUID id) {
        return jdbc.query("SELECT status FROM clusters WHERE id=:id", new MapSqlParameterSource("id", id),
                (rs, row) -> rs.getString(1)).stream().findFirst()
                .orElseThrow(() -> new NoSuchElementException("Cluster was not found."));
    }
    private int activeAttempts(UUID id) { Integer count = jdbc.queryForObject("SELECT count(*) FROM job_attempts WHERE cluster_id=:id AND status IN ('ROUTED_TO_CLUSTER','ASSIGNED','STARTING','RUNNING')", new MapSqlParameterSource("id", id), Integer.class); return count == null ? 0 : count; }
    private void insert(UUID id, String type, String targetType, UUID targetId, UUID requester, String state, String result, Instant now) {
        jdbc.update("""
                INSERT INTO administrative_operations(id,operation_type,target_type,target_id,requester_id,state,requested_at,started_at,finished_at,safe_result)
                VALUES (:id,:type,:targetType,:targetId,:requester,:state,:now,:now,:finished,:result)
                """, new MapSqlParameterSource().addValue("id",id).addValue("type",type).addValue("targetType",targetType)
                .addValue("targetId",targetId).addValue("requester",requester).addValue("state",state)
                .addValue("now",timestamp(now)).addValue("finished",state.equals("RUNNING") ? null : timestamp(now)).addValue("result",result));
    }
    private Timestamp timestamp(Instant value) { return value == null ? null : Timestamp.from(value); }
    private Instant instant(Timestamp value) { return value == null ? null : value.toInstant(); }
}
