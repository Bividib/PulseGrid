package com.pulsegrid.controlplane.cluster.configuration;

import com.pulsegrid.common.domain.WorkerStatus;
import com.pulsegrid.controlplane.cluster.registry.ConfiguredWorker;
import com.pulsegrid.controlplane.cluster.registry.WorkerRegistry;
import com.pulsegrid.controlplane.cluster.registry.WorkerSnapshot;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LocalTopologyBootstrapTest {
    @Test
    void retainsInactiveWorkerForManagementWithoutProvisioningItsBrokerConsumer() {
        UUID clusterId = UUID.randomUUID();
        UUID workerId = UUID.randomUUID();
        LocalTopology topology = new LocalTopology(
                List.of(new LocalTopology.ClusterDefinition(clusterId, "Americas", "am", "", 4, 4096, 0)),
                List.of(new LocalTopology.WorkerDefinition(
                        workerId, clusterId, "worker-am-b", 2, 2048, 0, "", false, false)));
        LocalTopologyStore store = mock(LocalTopologyStore.class);
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        WorkerRegistry registry = mock(WorkerRegistry.class);
        LocalWorkerMessagingProvisioner messaging = mock(LocalWorkerMessagingProvisioner.class);
        when(store.read()).thenReturn(topology);
        when(jdbc.update(anyString(), any(MapSqlParameterSource.class))).thenReturn(0, 1);
        when(registry.get(workerId)).thenThrow(new IllegalArgumentException("missing"));
        when(jdbc.queryForObject(anyString(), any(MapSqlParameterSource.class), eq(String.class)))
                .thenReturn("KILLED");

        new LocalTopologyBootstrap(store, jdbc, registry, messaging).run(mock(ApplicationArguments.class));

        verify(messaging, never()).ensureWorker(anyString(), anyString());
        ArgumentCaptor<ConfiguredWorker> worker = ArgumentCaptor.forClass(ConfiguredWorker.class);
        verify(registry).addConfigured(worker.capture());
        assertThat(worker.getValue().status()).isEqualTo(WorkerStatus.KILLED);
    }

    @Test
    void preservesPersistedLifecycleStateDuringTopologyReconciliation() {
        UUID clusterId = UUID.randomUUID();
        UUID workerId = UUID.randomUUID();
        LocalTopology topology = new LocalTopology(
                List.of(new LocalTopology.ClusterDefinition(
                        clusterId, "Americas", "am", "", 4, 4096, 0)),
                List.of(new LocalTopology.WorkerDefinition(
                        workerId, clusterId, "worker-am-a", 2, 2048, 0, "", true, true)));
        LocalTopologyStore store = mock(LocalTopologyStore.class);
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        WorkerRegistry registry = mock(WorkerRegistry.class);
        LocalWorkerMessagingProvisioner messaging = mock(LocalWorkerMessagingProvisioner.class);
        when(store.read()).thenReturn(topology);
        when(jdbc.update(anyString(), any(MapSqlParameterSource.class))).thenReturn(0, 1);
        when(registry.get(workerId)).thenThrow(new IllegalArgumentException("missing"));
        when(jdbc.queryForObject(anyString(), any(MapSqlParameterSource.class), eq(String.class)))
                .thenReturn("KILLED");

        new LocalTopologyBootstrap(store, jdbc, registry, messaging).run(mock(ApplicationArguments.class));

        ArgumentCaptor<ConfiguredWorker> worker = ArgumentCaptor.forClass(ConfiguredWorker.class);
        verify(registry).addConfigured(worker.capture());
        assertThat(worker.getValue().status()).isEqualTo(WorkerStatus.KILLED);

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc, times(2)).update(sql.capture(), any(MapSqlParameterSource.class));
        assertThat(sql.getAllValues().stream().filter(value -> value.contains("ON CONFLICT")).findFirst())
                .hasValueSatisfying(value -> assertThat(value)
                        .doesNotContain("status=EXCLUDED.status")
                        .contains("workers.status = 'KILLED'"));
    }

    @Test
    void activeWorkerWithRoutingDisabledIsMadeNonSchedulable() {
        UUID clusterId = UUID.randomUUID();
        UUID workerId = UUID.randomUUID();
        LocalTopology topology = new LocalTopology(
                List.of(new LocalTopology.ClusterDefinition(clusterId, "Americas", "am", "", 4, 4096, 0)),
                List.of(new LocalTopology.WorkerDefinition(
                        workerId, clusterId, "worker-am-b", 2, 2048, 0, "", false, true)));
        LocalTopologyStore store = mock(LocalTopologyStore.class);
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        WorkerRegistry registry = mock(WorkerRegistry.class);
        LocalWorkerMessagingProvisioner messaging = mock(LocalWorkerMessagingProvisioner.class);
        WorkerSnapshot registered = mock(WorkerSnapshot.class);
        when(registered.status()).thenReturn(WorkerStatus.READY);
        when(store.read()).thenReturn(topology);
        when(jdbc.update(anyString(), any(MapSqlParameterSource.class))).thenReturn(0, 1);
        when(registry.get(workerId)).thenReturn(registered);

        new LocalTopologyBootstrap(store, jdbc, registry, messaging).run(mock(ApplicationArguments.class));

        verify(registry).setRoutingEnabled(workerId, false);
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc, times(2)).update(sql.capture(), any(MapSqlParameterSource.class));
        assertThat(sql.getAllValues().stream().filter(value -> value.contains("ON CONFLICT")).findFirst())
                .hasValueSatisfying(value -> assertThat(value)
                        .contains("WHEN NOT EXCLUDED.routing_enabled")
                        .contains("THEN 'DRAINING'"));
    }

    @Test
    void inactiveWorkerIsMadeOfflineEvenWhenPreviouslyReady() {
        UUID clusterId = UUID.randomUUID();
        UUID workerId = UUID.randomUUID();
        LocalTopology topology = new LocalTopology(
                List.of(new LocalTopology.ClusterDefinition(clusterId, "Americas", "am", "", 4, 4096, 0)),
                List.of(new LocalTopology.WorkerDefinition(
                        workerId, clusterId, "worker-am-b", 2, 2048, 0, "", false, false)));
        LocalTopologyStore store = mock(LocalTopologyStore.class);
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        WorkerRegistry registry = mock(WorkerRegistry.class);
        LocalWorkerMessagingProvisioner messaging = mock(LocalWorkerMessagingProvisioner.class);
        WorkerSnapshot registered = mock(WorkerSnapshot.class);
        when(registered.status()).thenReturn(WorkerStatus.READY);
        when(store.read()).thenReturn(topology);
        when(jdbc.update(anyString(), any(MapSqlParameterSource.class))).thenReturn(0, 1);
        when(registry.get(workerId)).thenReturn(registered);

        new LocalTopologyBootstrap(store, jdbc, registry, messaging).run(mock(ApplicationArguments.class));

        verify(registry).markOffline(workerId);
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc, times(2)).update(sql.capture(), any(MapSqlParameterSource.class));
        assertThat(sql.getAllValues().stream().filter(value -> value.contains("ON CONFLICT")).findFirst())
                .hasValueSatisfying(value -> assertThat(value).contains("WHEN NOT :active THEN 'OFFLINE'"));
    }

    @Test
    void retiredWorkerInStaleTopologyRemainsRetiredAndUnregistered() {
        UUID clusterId = UUID.randomUUID();
        UUID workerId = UUID.randomUUID();
        LocalTopology topology = new LocalTopology(
                List.of(new LocalTopology.ClusterDefinition(clusterId, "Americas", "am", "", 4, 4096, 0)),
                List.of(new LocalTopology.WorkerDefinition(
                        workerId, clusterId, "worker-am-retired", 2, 2048, 0, "", true, true)));
        LocalTopologyStore store = mock(LocalTopologyStore.class);
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        WorkerRegistry registry = mock(WorkerRegistry.class);
        LocalWorkerMessagingProvisioner messaging = mock(LocalWorkerMessagingProvisioner.class);
        when(store.read()).thenReturn(topology);
        when(jdbc.update(anyString(), any(MapSqlParameterSource.class))).thenReturn(0, 1);
        when(registry.get(workerId)).thenThrow(new IllegalArgumentException("missing"));
        when(jdbc.queryForObject(anyString(), any(MapSqlParameterSource.class), eq(Boolean.class)))
                .thenReturn(true);

        new LocalTopologyBootstrap(store, jdbc, registry, messaging).run(mock(ApplicationArguments.class));

        verify(registry, never()).addConfigured(any(ConfiguredWorker.class));
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc, times(2)).update(sql.capture(), any(MapSqlParameterSource.class));
        assertThat(sql.getAllValues().stream().filter(value -> value.contains("ON CONFLICT")).findFirst())
                .hasValueSatisfying(value -> assertThat(value)
                        .contains("retired_at=workers.retired_at")
                        .contains("WHEN workers.retired_at IS NOT NULL THEN workers.status"));
    }
}
