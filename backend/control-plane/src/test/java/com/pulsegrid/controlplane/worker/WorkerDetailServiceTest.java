package com.pulsegrid.controlplane.worker;

import com.pulsegrid.controlplane.cluster.configuration.ClusterConfigurationService;
import com.pulsegrid.controlplane.cluster.configuration.LocalTopology;
import com.pulsegrid.controlplane.cluster.configuration.LocalTopologyStore;
import com.pulsegrid.controlplane.cluster.configuration.LocalWorkerProcessService;
import com.pulsegrid.controlplane.cluster.registry.WorkerRegistry;
import com.pulsegrid.controlplane.persistence.JsonbMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import java.sql.ResultSet;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.UnaryOperator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WorkerDetailServiceTest {
    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void failedStartRestoresTopologyAndDurableOfflineState() throws Exception {
        UUID workerId = UUID.randomUUID();
        UUID clusterId = UUID.randomUUID();
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        WorkerRegistry registry = mock(WorkerRegistry.class);
        ClusterConfigurationService clusterConfiguration = mock(ClusterConfigurationService.class);
        LocalTopologyStore topology = mock(LocalTopologyStore.class);
        LocalWorkerProcessService processes = mock(LocalWorkerProcessService.class);
        JsonbMapper json = mock(JsonbMapper.class);
        ResultSet resultSet = mock(ResultSet.class);
        LocalTopology.WorkerDefinition original = new LocalTopology.WorkerDefinition(
                workerId, clusterId, "worker-am-a", 2, 2048, 0, "", false, false);

        when(resultSet.next()).thenReturn(true);
        when(resultSet.getObject("id", UUID.class)).thenReturn(workerId);
        when(resultSet.getObject("cluster_id", UUID.class)).thenReturn(clusterId);
        when(resultSet.getString("name")).thenReturn("worker-am-a");
        when(resultSet.getString("display_label")).thenReturn("");
        when(resultSet.getString("notes")).thenReturn("");
        when(resultSet.getBoolean("routing_enabled")).thenReturn(false);
        when(resultSet.getString("tags")).thenReturn("{}");
        when(resultSet.getString("cluster_name")).thenReturn("Americas Local Cluster");
        when(resultSet.getString("region")).thenReturn("am");
        when(resultSet.getString("status")).thenReturn("OFFLINE");
        when(json.readStringMap("{}")).thenReturn(Map.of());
        doAnswer(invocation -> ((ResultSetExtractor) invocation.getArgument(2)).extractData(resultSet))
                .when(jdbc).query(anyString(), any(SqlParameterSource.class), any(ResultSetExtractor.class));
        when(topology.read()).thenReturn(new LocalTopology(List.of(), List.of(original)));
        when(processes.isRunning(workerId, "worker-am-a")).thenReturn(false);
        doThrow(new IllegalStateException("launch failed")).when(processes).start(original, "am");

        WorkerDetailService service = new WorkerDetailService(
                jdbc, registry, clusterConfiguration, topology, processes, json,
                Clock.fixed(Instant.parse("2026-08-19T12:00:00Z"), ZoneOffset.UTC));

        assertThatThrownBy(() -> service.start(UUID.randomUUID(), workerId))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("launch failed");

        ArgumentCaptor<UnaryOperator<LocalTopology.WorkerDefinition>> updates =
                ArgumentCaptor.forClass(UnaryOperator.class);
        verify(topology, times(2)).updateWorker(org.mockito.ArgumentMatchers.eq(workerId), updates.capture());
        assertThat(updates.getAllValues().get(0).apply(original).active()).isTrue();
        assertThat(updates.getAllValues().get(0).apply(original).routingEnabled()).isTrue();
        assertThat(updates.getAllValues().get(1).apply(updates.getAllValues().get(0).apply(original)))
                .isEqualTo(original);
        verify(registry).markOffline(workerId);
        verify(jdbc, times(2)).update(anyString(), any(SqlParameterSource.class));
    }
}
