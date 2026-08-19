package com.pulsegrid.controlplane.metrics;

import com.pulsegrid.controlplane.cluster.ClusterReader;
import com.pulsegrid.controlplane.cluster.registry.WorkerRegistry;
import com.pulsegrid.controlplane.cluster.registry.WorkerView;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MetricSampleServiceTest {
    @Test
    void neverStartedWorkerDoesNotReceiveAHealthyHeartbeatAgeSample() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        ClusterReader clusters = mock(ClusterReader.class);
        WorkerRegistry workers = mock(WorkerRegistry.class);
        WorkerView worker = mock(WorkerView.class);
        when(clusters.list()).thenReturn(List.of());
        when(worker.workerId()).thenReturn(UUID.randomUUID());
        when(worker.activeAttempts()).thenReturn(List.of());
        when(worker.receivedAt()).thenReturn(null);
        when(workers.list()).thenReturn(List.of(worker));
        MetricSampleService service = new MetricSampleService(
                jdbc, clusters, workers,
                Clock.fixed(Instant.parse("2026-08-19T12:00:00Z"), ZoneOffset.UTC));

        service.sample();

        ArgumentCaptor<SqlParameterSource> samples = ArgumentCaptor.forClass(SqlParameterSource.class);
        verify(jdbc, times(7)).update(anyString(), samples.capture());
        assertThat(samples.getAllValues().stream()
                .map(value -> (String) ((MapSqlParameterSource) value).getValue("metric")))
                .doesNotContain("heartbeat_age_seconds");
    }
}
