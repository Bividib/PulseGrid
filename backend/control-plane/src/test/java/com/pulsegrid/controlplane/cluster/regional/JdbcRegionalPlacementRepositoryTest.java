package com.pulsegrid.controlplane.cluster.regional;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulsegrid.common.domain.AttemptStatus;
import com.pulsegrid.common.domain.JobStatus;
import com.pulsegrid.common.domain.WorkerStatus;
import com.pulsegrid.common.events.EventEnvelope;
import com.pulsegrid.common.messaging.MessageTypes;
import com.pulsegrid.common.messaging.TopicNames;
import com.pulsegrid.common.messaging.commands.RunAttemptCommand;
import com.pulsegrid.common.resources.ResourceProfile;
import com.pulsegrid.controlplane.cluster.placement.WorkerPlacementRequest;
import com.pulsegrid.controlplane.cluster.registry.WorkerSnapshot;
import com.pulsegrid.controlplane.persistence.JsonbMapper;
import com.pulsegrid.controlplane.persistence.SqlLoader;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.postgresql.util.PGobject;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import java.sql.ResultSet;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JdbcRegionalPlacementRepositoryTest {
    private static final Instant NOW = Instant.parse("2026-06-20T12:00:00Z");
    private static final UUID JOB_ID = UUID.fromString("30000000-0000-0000-0000-000000000001");
    private static final UUID ATTEMPT_ID = UUID.fromString("40000000-0000-0000-0000-000000000001");
    private static final UUID CLUSTER_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID WORKER_ID = UUID.fromString("20000000-0000-0000-0000-000000000001");

    private final NamedParameterJdbcTemplate jdbcTemplate = mock(NamedParameterJdbcTemplate.class);
    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
    private final RegionalPlacementProperties properties = properties();
    private final JdbcRegionalPlacementRepository repository = new JdbcRegionalPlacementRepository(
            jdbcTemplate,
            new JsonbMapper(objectMapper),
            new SqlLoader(new DefaultResourceLoader()),
            properties,
            Clock.fixed(NOW, ZoneOffset.UTC)
    );

    @Test
    void assignsRoutedAttemptAndCreatesRunCommandOutboxMessage() throws Exception {
        stubPlacementState(JobStatus.ROUTED, AttemptStatus.ROUTED_TO_CLUSTER, null, WorkerStatus.HEALTHY);
        stubReservations(0, 0, 0);
        when(jdbcTemplate.update(anyString(), any(SqlParameterSource.class))).thenReturn(1);

        RegionalPlacementResult result = repository.assign(request(), worker());

        assertThat(result.status()).isEqualTo(RegionalPlacementStatus.ASSIGNED);

        ArgumentCaptor<SqlParameterSource> updates = ArgumentCaptor.forClass(SqlParameterSource.class);
        verify(jdbcTemplate, times(5)).update(anyString(), updates.capture());

        MapSqlParameterSource attemptUpdate = (MapSqlParameterSource) updates.getAllValues().get(0);
        assertThat(attemptUpdate.getValue("status")).isEqualTo("ASSIGNED");
        assertThat(attemptUpdate.getValue("workerId")).isEqualTo(WORKER_ID);
        assertThat(attemptUpdate.getValue("assignmentGeneration")).isEqualTo(1);
        assertThat((String) attemptUpdate.getValue("fencingToken")).isNotBlank();
        assertThat(attemptUpdate.getValue("leaseExpiresAt")).isEqualTo(java.sql.Timestamp.from(NOW.plusSeconds(300)));

        MapSqlParameterSource outboxInsert = (MapSqlParameterSource) updates.getAllValues().get(4);
        assertThat(outboxInsert.getValue("eventType")).isEqualTo(MessageTypes.RUN_ATTEMPT);
        assertThat(outboxInsert.getValue("topic")).isEqualTo(TopicNames.workerRunAttempt("eu", "worker-eu-a"));

        PGobject payload = (PGobject) outboxInsert.getValue("payload");
        EventEnvelope<RunAttemptCommand> envelope = readRunAttemptEnvelope(payload.getValue());
        assertThat(envelope.eventType()).isEqualTo(MessageTypes.RUN_ATTEMPT);
        assertThat(envelope.payload().workerId()).isEqualTo(WORKER_ID);
        assertThat(envelope.payload().workerName()).isEqualTo("worker-eu-a");
        assertThat(envelope.payload().assignmentGeneration()).isEqualTo(1);
        assertThat(envelope.payload().fencingToken()).isEqualTo(attemptUpdate.getValue("fencingToken"));
    }

    @Test
    void duplicateCommandForSameAssignedWorkerIsIdempotent() throws Exception {
        stubPlacementState(JobStatus.SCHEDULED, AttemptStatus.ASSIGNED, WORKER_ID, WorkerStatus.HEALTHY);

        RegionalPlacementResult result = repository.assign(request(), worker());

        assertThat(result.status()).isEqualTo(RegionalPlacementStatus.ALREADY_ASSIGNED);
        verify(jdbcTemplate, never()).update(anyString(), any(SqlParameterSource.class));
    }

    @Test
    void durableCapacityRecheckCanRejectChosenWorker() throws Exception {
        stubPlacementState(JobStatus.ROUTED, AttemptStatus.ROUTED_TO_CLUSTER, null, WorkerStatus.HEALTHY);
        stubReservations(2, 2048, 0);

        RegionalPlacementResult result = repository.assign(request(), worker());

        assertThat(result.status()).isEqualTo(RegionalPlacementStatus.INSUFFICIENT_CAPACITY);
        verify(jdbcTemplate, never()).update(anyString(), any(SqlParameterSource.class));
    }

    @Test
    void routingDisabledWorkerCannotReceiveAnAttemptEvenWhenReady() throws Exception {
        stubPlacementState(JobStatus.ROUTED, AttemptStatus.ROUTED_TO_CLUSTER, null, WorkerStatus.READY, false);

        RegionalPlacementResult result = repository.assign(request(), worker());

        assertThat(result.status()).isEqualTo(RegionalPlacementStatus.WORKER_NOT_AVAILABLE);
        verify(jdbcTemplate, never()).update(anyString(), any(SqlParameterSource.class));
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private void stubPlacementState(
            JobStatus jobStatus,
            AttemptStatus attemptStatus,
            UUID assignedWorkerId,
            WorkerStatus workerStatus
    ) throws Exception {
        stubPlacementState(jobStatus, attemptStatus, assignedWorkerId, workerStatus, true);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private void stubPlacementState(
            JobStatus jobStatus,
            AttemptStatus attemptStatus,
            UUID assignedWorkerId,
            WorkerStatus workerStatus,
            boolean routingEnabled
    ) throws Exception {
        when(jdbcTemplate.query(contains("FROM job_attempts"), any(SqlParameterSource.class), any(RowMapper.class)))
                .thenAnswer(invocation -> {
                    RowMapper mapper = invocation.getArgument(2);
                    ResultSet resultSet = mock(ResultSet.class);
                    when(resultSet.getObject("job_id", UUID.class)).thenReturn(JOB_ID);
                    when(resultSet.getString("job_status")).thenReturn(jobStatus.name());
                    when(resultSet.getObject("current_attempt_id", UUID.class)).thenReturn(ATTEMPT_ID);
                    when(resultSet.getObject("attempt_id", UUID.class)).thenReturn(ATTEMPT_ID);
                    when(resultSet.getInt("attempt_number")).thenReturn(1);
                    when(resultSet.getString("attempt_status")).thenReturn(attemptStatus.name());
                    when(resultSet.getObject("cluster_id", UUID.class)).thenReturn(CLUSTER_ID);
                    when(resultSet.getObject("attempt_worker_id", UUID.class)).thenReturn(assignedWorkerId);
                    when(resultSet.getInt("assignment_generation")).thenReturn(0);
                    when(resultSet.getObject("worker_cluster_id", UUID.class)).thenReturn(CLUSTER_ID);
                    when(resultSet.getString("worker_status")).thenReturn(workerStatus.name());
                    when(resultSet.getBoolean("worker_routing_enabled")).thenReturn(routingEnabled);
                    when(resultSet.getInt("worker_total_cpu")).thenReturn(2);
                    when(resultSet.getInt("worker_total_memory_mb")).thenReturn(2048);
                    when(resultSet.getObject("worker_total_vram_mb", Integer.class)).thenReturn(null);
                    return List.of(mapper.mapRow(resultSet, 0));
                });
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private void stubReservations(int cpu, int memoryMb, int vramMb) throws Exception {
        when(jdbcTemplate.queryForObject(contains("FROM resource_allocations"), any(SqlParameterSource.class), any(RowMapper.class)))
                .thenAnswer(invocation -> {
                    RowMapper mapper = invocation.getArgument(2);
                    ResultSet resultSet = mock(ResultSet.class);
                    when(resultSet.getInt("cpu_reserved")).thenReturn(cpu);
                    when(resultSet.getInt("memory_mb_reserved")).thenReturn(memoryMb);
                    when(resultSet.getInt("vram_mb_reserved")).thenReturn(vramMb);
                    return mapper.mapRow(resultSet, 0);
                });
    }

    private EventEnvelope<RunAttemptCommand> readRunAttemptEnvelope(String json) {
        try {
            var type = objectMapper.getTypeFactory()
                    .constructParametricType(EventEnvelope.class, RunAttemptCommand.class);
            return objectMapper.readValue(json, type);
        } catch (Exception ex) {
            throw new AssertionError("Failed to read run attempt envelope", ex);
        }
    }

    private WorkerPlacementRequest request() {
        return new WorkerPlacementRequest(
                JOB_ID,
                ATTEMPT_ID,
                1,
                CLUSTER_ID,
                "eu",
                "alpine:latest",
                "echo hello",
                Map.of("MODE", "test"),
                ResourceProfile.of(1, 512, null),
                60,
                Map.of("tier", "small")
        );
    }

    private WorkerSnapshot worker() {
        return new WorkerSnapshot(
                WORKER_ID,
                UUID.fromString("50000000-0000-0000-0000-000000000001"),
                CLUSTER_ID,
                "worker-eu-a",
                "eu",
                1,
                WorkerStatus.HEALTHY,
                2,
                2048,
                null,
                2,
                2048,
                null,
                null,
                Map.of("tier", "small"),
                NOW,
                NOW
        );
    }

    private RegionalPlacementProperties properties() {
        RegionalPlacementProperties value = new RegionalPlacementProperties();
        value.setAssignmentLeaseDuration(Duration.ofMinutes(5));
        return value;
    }
}
