package com.pulsegrid.controlplane.scheduler.global;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulsegrid.common.domain.JobStatus;
import com.pulsegrid.common.domain.RegionMode;
import com.pulsegrid.common.events.EventEnvelope;
import com.pulsegrid.common.messaging.MessageTypes;
import com.pulsegrid.common.messaging.TopicNames;
import com.pulsegrid.common.messaging.commands.PlaceAttemptCommand;
import com.pulsegrid.common.resources.ResourceProfile;
import com.pulsegrid.common.scheduling.RegionConstraint;
import com.pulsegrid.controlplane.persistence.JsonbMapper;
import com.pulsegrid.controlplane.persistence.SqlLoader;
import com.pulsegrid.controlplane.scheduler.policy.ClusterChoice;
import com.pulsegrid.controlplane.scheduler.policy.JobCandidate;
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
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GlobalSchedulerStoreTest {
    private static final Instant NOW = Instant.parse("2026-06-20T12:00:00Z");
    private static final UUID JOB_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID CLUSTER_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");

    private final NamedParameterJdbcTemplate jdbcTemplate = mock(NamedParameterJdbcTemplate.class);
    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
    private final JsonbMapper jsonbMapper = new JsonbMapper(objectMapper);
    private final SqlLoader sqlLoader = new SqlLoader(new DefaultResourceLoader());
    private final GlobalSchedulerProperties properties = schedulerProperties();
    private final GlobalSchedulerStore store = new GlobalSchedulerStore(
            jdbcTemplate,
            jsonbMapper,
            sqlLoader,
            Clock.fixed(NOW, ZoneOffset.UTC),
            properties
    );

    @Test
    void lockEligibleJobsUsesSkipLocked() {
        when(jdbcTemplate.query(anyString(), any(SqlParameterSource.class), any(RowMapper.class)))
                .thenReturn(java.util.List.of());

        store.lockEligibleJobs();

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<SqlParameterSource> params = ArgumentCaptor.forClass(SqlParameterSource.class);
        verify(jdbcTemplate).query(sql.capture(), params.capture(), any(RowMapper.class));
        assertThat(sql.getValue()).contains("FOR UPDATE OF j SKIP LOCKED");
        assertThat(sql.getValue()).contains("j.status = 'CREATED'");
        assertThat(sql.getValue()).contains("s.scheduled_for <= now()");
        assertThat(((MapSqlParameterSource) params.getValue()).getValue("limit")).isEqualTo(50);
    }

    @Test
    void routeCreatesAttemptAndOutboxPlaceAttemptCommand() throws Exception {
        stubRouteDetails();
        when(jdbcTemplate.queryForObject(contains("SELECT COALESCE"), any(SqlParameterSource.class), eq(Integer.class)))
                .thenReturn(2);
        when(jdbcTemplate.update(anyString(), any(SqlParameterSource.class))).thenReturn(1);

        store.route(job(), new ClusterChoice(CLUSTER_ID, "eu"));

        ArgumentCaptor<SqlParameterSource> updates = ArgumentCaptor.forClass(SqlParameterSource.class);
        verify(jdbcTemplate, times(4)).update(anyString(), updates.capture());

        MapSqlParameterSource outboxArguments = (MapSqlParameterSource) updates.getAllValues().get(3);
        assertThat(outboxArguments.getValue("jobId")).isEqualTo(JOB_ID);
        assertThat(outboxArguments.getValue("eventType")).isEqualTo(MessageTypes.PLACE_ATTEMPT);
        assertThat(outboxArguments.getValue("topic")).isEqualTo(TopicNames.clusterPlaceAttempt("eu"));

        PGobject payload = (PGobject) outboxArguments.getValue("payload");
        EventEnvelope<PlaceAttemptCommand> envelope = readPlaceAttemptEnvelope(payload.getValue());
        assertThat(envelope.eventId()).isEqualTo(outboxArguments.getValue("outboxId"));
        assertThat(envelope.eventType()).isEqualTo(MessageTypes.PLACE_ATTEMPT);
        assertThat(envelope.correlationId()).isEqualTo(JOB_ID);
        assertThat(envelope.occurredAt()).isEqualTo(NOW);
        assertThat(envelope.payload().attemptNumber()).isEqualTo(2);
        assertThat(envelope.payload().clusterId()).isEqualTo(CLUSTER_ID);
        assertThat(envelope.payload().region()).isEqualTo("eu");
        assertThat(envelope.payload().image()).isEqualTo("python:3.11");
        assertThat(envelope.payload().environment()).containsEntry("MODE", "test");
    }

    @Test
    void findCandidateClustersExpiresStaleCapacitySnapshots() throws Exception {
        when(jdbcTemplate.query(contains("FROM clusters"), any(SqlParameterSource.class), any(RowMapper.class)))
                .thenAnswer(invocation -> {
                    @SuppressWarnings("unchecked")
                    RowMapper<Object> mapper = invocation.getArgument(2);
                    return java.util.List.of(mapper.mapRow(clusterRow(NOW.minusSeconds(31)), 0));
                });

        var clusters = store.findCandidateClusters();

        assertThat(clusters).singleElement()
                .satisfies(cluster -> assertThat(cluster.capacityFresh()).isFalse());
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private void stubRouteDetails() throws Exception {
        when(jdbcTemplate.queryForObject(contains("SELECT s.image"), any(SqlParameterSource.class), any(RowMapper.class)))
                .thenAnswer(invocation -> {
                    RowMapper mapper = invocation.getArgument(2);
                    ResultSet resultSet = mock(ResultSet.class);
                    when(resultSet.getString("image")).thenReturn("python:3.11");
                    when(resultSet.getString("command")).thenReturn("python main.py");
                    when(resultSet.getString("environment")).thenReturn("{\"MODE\":\"test\"}");
                    when(resultSet.getInt("timeout_seconds")).thenReturn(60);
                    return mapper.mapRow(resultSet, 0);
                });
    }

    private EventEnvelope<PlaceAttemptCommand> readPlaceAttemptEnvelope(String json) {
        try {
            var type = objectMapper.getTypeFactory()
                    .constructParametricType(EventEnvelope.class, PlaceAttemptCommand.class);
            return objectMapper.readValue(json, type);
        } catch (Exception ex) {
            throw new AssertionError("Failed to read place attempt envelope", ex);
        }
    }

    private JobCandidate job() {
        return new JobCandidate(
                JOB_ID,
                UUID.randomUUID(),
                JobStatus.QUEUED,
                NOW,
                null,
                0,
                60,
                new RegionConstraint(RegionMode.ANY, null),
                ResourceProfile.of(1, 512, null),
                Map.of("project", "demo")
        );
    }

    private ResultSet clusterRow(Instant lastCapacityReportAt) throws Exception {
        ResultSet resultSet = mock(ResultSet.class);
        when(resultSet.getObject("id", UUID.class)).thenReturn(CLUSTER_ID);
        when(resultSet.getString("name")).thenReturn("Europe Local Cluster");
        when(resultSet.getString("region")).thenReturn("eu");
        when(resultSet.getString("status")).thenReturn("HEALTHY");
        when(resultSet.getTimestamp("last_capacity_report_at")).thenReturn(java.sql.Timestamp.from(lastCapacityReportAt));
        when(resultSet.getString("capacity_snapshot")).thenReturn("""
                {
                  "available_cpu": 2,
                  "available_memory_mb": 2048,
                  "available_vram_mb": null
                }
                """);
        when(resultSet.getInt("worker_available_cpu")).thenReturn(2);
        when(resultSet.getInt("worker_available_memory_mb")).thenReturn(2048);
        when(resultSet.getObject("worker_available_vram_mb", Integer.class)).thenReturn(null);
        when(resultSet.getInt("queue_depth")).thenReturn(0);
        when(resultSet.getString("tags")).thenReturn("{}");
        return resultSet;
    }

    private GlobalSchedulerProperties schedulerProperties() {
        GlobalSchedulerProperties value = new GlobalSchedulerProperties();
        value.setClusterCapacityTtlSeconds(30);
        return value;
    }
}
