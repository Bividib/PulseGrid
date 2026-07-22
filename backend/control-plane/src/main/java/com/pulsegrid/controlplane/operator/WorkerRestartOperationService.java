package com.pulsegrid.controlplane.operator;

import com.pulsegrid.common.events.EventEnvelope;
import com.pulsegrid.common.messaging.MessageTypes;
import com.pulsegrid.common.messaging.TopicNames;
import com.pulsegrid.common.messaging.commands.RestartWorkerCommand;
import com.pulsegrid.controlplane.cluster.registry.WorkerRegistry;
import com.pulsegrid.controlplane.cluster.configuration.LocalTopology;
import com.pulsegrid.controlplane.cluster.configuration.LocalTopologyStore;
import com.pulsegrid.controlplane.persistence.JsonbMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.List;

@Service
public class WorkerRestartOperationService {
    private final NamedParameterJdbcTemplate jdbc;
    private final JsonbMapper json;
    private final Clock clock;
    private final WorkerRegistry workerRegistry;
    private final LocalTopologyStore topology;

    public WorkerRestartOperationService(
            NamedParameterJdbcTemplate jdbc,
            JsonbMapper json,
            Clock clock,
            WorkerRegistry workerRegistry,
            LocalTopologyStore topology
    ) {
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
        this.workerRegistry = workerRegistry;
        this.topology = topology;
    }

    @Transactional
    public OperatorOperation restart(UUID requester, UUID workerId) {
        WorkerTarget worker = jdbc.query("""
                SELECT w.name,c.region,w.worker_session_id,w.status
                FROM workers w JOIN clusters c ON c.id=w.cluster_id
                WHERE w.id=:id
                FOR UPDATE OF w
                """, new MapSqlParameterSource("id", workerId), (rs, row) -> new WorkerTarget(
                rs.getString(1), rs.getString(2), rs.getObject(3, UUID.class), rs.getString(4))).stream().findFirst()
                .orElseThrow(() -> new NoSuchElementException("Worker was not found."));
        Integer active = jdbc.queryForObject("""
                SELECT count(*) FROM job_attempts
                WHERE worker_id=:id AND status IN ('ASSIGNED','STARTING','RUNNING')
                """, new MapSqlParameterSource("id", workerId), Integer.class);
        Instant now = clock.instant();
        UUID operationId = UUID.randomUUID();
        if (active != null && active > 0) {
            insert(operationId, workerId, requester, worker.sessionId(), "FAILED",
                    "Worker restart was rejected because an attempt is active.", now, true);
            return get(operationId);
        }
        if (!List.of("READY", "DRAINED").contains(worker.status())) {
            insert(operationId, workerId, requester, worker.sessionId(), "FAILED",
                    "Worker restart is available only when the worker is ready or drained.", now, true);
            return get(operationId);
        }

        insert(operationId, workerId, requester, worker.sessionId(), "RUNNING",
                "Restart command accepted; waiting for a new worker session and fresh heartbeat.", now, false);
        workerRegistry.fenceForRestart(workerId, worker.sessionId());
        releaseFenceIfTransactionRollsBack(workerId, worker.sessionId());
        UUID eventId = UUID.randomUUID();
        RestartWorkerCommand command = new RestartWorkerCommand(workerId, worker.name(), worker.region(), operationId);
        EventEnvelope<RestartWorkerCommand> envelope = new EventEnvelope<>(
                eventId, MessageTypes.RESTART_WORKER, "v1", operationId, now, command);
        jdbc.update("""
                INSERT INTO outbox_events(id,aggregate_type,aggregate_id,event_type,topic,payload,status,publish_attempts,available_at,created_at)
                VALUES (:id,'worker',:workerId,:type,:topic,:payload,'PENDING',0,:now,:now)
                """, new MapSqlParameterSource().addValue("id", eventId).addValue("workerId", workerId)
                .addValue("type", MessageTypes.RESTART_WORKER)
                .addValue("topic", TopicNames.workerRestart(worker.region(), worker.name()))
                .addValue("payload", json.toJsonb(envelope)).addValue("now", Timestamp.from(now)));
        jdbc.update("UPDATE workers SET status='RESTART_QUEUED',routing_enabled=TRUE,last_status_change_at=:now,updated_at=:now WHERE id=:id",
                new MapSqlParameterSource().addValue("now", Timestamp.from(now)).addValue("id", workerId));
        topology.updateWorker(workerId, value -> new LocalTopology.WorkerDefinition(
                value.id(), value.clusterId(), value.name(), value.cpu(), value.memoryMb(), value.vramMb(),
                value.notes(), true, value.active()));
        return get(operationId);
    }

    private void releaseFenceIfTransactionRollsBack(UUID workerId, UUID baselineSessionId) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != TransactionSynchronization.STATUS_COMMITTED) {
                    workerRegistry.releaseRestartFence(workerId, baselineSessionId);
                }
            }
        });
    }

    @Scheduled(fixedDelay = 2000)
    @Transactional
    public void finish() {
        Instant now = clock.instant();
        jdbc.update("""
                UPDATE administrative_operations operation
                SET state='SUCCEEDED',finished_at=:now,updated_at=:now,
                  safe_result='Worker restarted and returned with a new session and fresh healthy heartbeat.'
                FROM workers worker
                WHERE operation.operation_type='WORKER_RESTART' AND operation.state='RUNNING'
                  AND worker.id=operation.target_id AND worker.status='READY'
                  AND worker.last_seen_at>operation.requested_at
                  AND worker.worker_session_id IS DISTINCT FROM operation.baseline_worker_session_id
                """, new MapSqlParameterSource("now", Timestamp.from(now)));

        List<RestartTimeout> timedOut = jdbc.query("""
                SELECT id,target_id,baseline_worker_session_id
                FROM administrative_operations
                WHERE operation_type='WORKER_RESTART' AND state='RUNNING'
                  AND requested_at < :timeoutAt
                FOR UPDATE
                """, new MapSqlParameterSource("timeoutAt", Timestamp.from(now.minusSeconds(90))),
                (rs, row) -> new RestartTimeout(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                        rs.getObject(3, UUID.class)));
        for (RestartTimeout timeout : timedOut) {
            workerRegistry.releaseRestartFence(timeout.workerId(), timeout.baselineSessionId());
            workerRegistry.markUnknown(timeout.workerId());
            jdbc.update("UPDATE workers SET status='UNKNOWN',last_status_change_at=:now,updated_at=:now WHERE id=:id",
                    new MapSqlParameterSource("id", timeout.workerId()).addValue("now", Timestamp.from(now)));
            jdbc.update("""
                    UPDATE administrative_operations SET state='FAILED',finished_at=:now,updated_at=:now,
                      safe_result='Worker restart timed out before a replacement session became ready.'
                    WHERE id=:id
                    """, new MapSqlParameterSource("id", timeout.operationId()).addValue("now", Timestamp.from(now)));
        }
    }

    public OperatorOperation get(UUID id) {
        return jdbc.query("""
                SELECT id,operation_type,target_type,target_id,requester_id,state,requested_at,started_at,finished_at,safe_result
                FROM administrative_operations WHERE id=:id
                """, new MapSqlParameterSource("id", id), (rs, row) -> new OperatorOperation(
                rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getObject(4, UUID.class),
                rs.getObject(5, UUID.class), rs.getString(6), rs.getTimestamp(7).toInstant(),
                rs.getTimestamp(8).toInstant(), rs.getTimestamp(9) == null ? null : rs.getTimestamp(9).toInstant(),
                rs.getString(10))).stream().findFirst()
                .orElseThrow(() -> new NoSuchElementException("Operation was not found."));
    }

    private void insert(UUID id, UUID target, UUID requester, UUID baselineSessionId, String state,
            String result, Instant now, boolean finished) {
        jdbc.update("""
                INSERT INTO administrative_operations(id,operation_type,target_type,target_id,requester_id,state,
                  requested_at,started_at,finished_at,safe_result,baseline_worker_session_id)
                VALUES (:id,'WORKER_RESTART','worker',:target,:requester,:state,:now,:now,:finished,:result,:baselineSessionId)
                """, new MapSqlParameterSource().addValue("id", id).addValue("target", target)
                .addValue("requester", requester).addValue("state", state).addValue("now", Timestamp.from(now))
                .addValue("finished", finished ? Timestamp.from(now) : null).addValue("result", result)
                .addValue("baselineSessionId", baselineSessionId));
    }

    private record WorkerTarget(String name, String region, UUID sessionId, String status) {}
    private record RestartTimeout(UUID operationId, UUID workerId, UUID baselineSessionId) {}
}
