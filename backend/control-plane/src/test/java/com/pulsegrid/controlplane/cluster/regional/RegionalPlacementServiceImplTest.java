package com.pulsegrid.controlplane.cluster.regional;

import com.pulsegrid.common.domain.WorkerStatus;
import com.pulsegrid.common.messaging.commands.PlaceAttemptCommand;
import com.pulsegrid.controlplane.cluster.placement.LocalPlacementPolicy;
import com.pulsegrid.controlplane.cluster.placement.WorkerChoice;
import com.pulsegrid.controlplane.cluster.placement.WorkerPlacementRequest;
import com.pulsegrid.controlplane.cluster.registry.WorkerRegistry;
import com.pulsegrid.controlplane.cluster.registry.WorkerSnapshot;
import com.pulsegrid.controlplane.cluster.resource.ResourceManager;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RegionalPlacementServiceImplTest {
    private final WorkerRegistry workerRegistry = mock(WorkerRegistry.class);
    private final LocalPlacementPolicy localPlacementPolicy = mock(LocalPlacementPolicy.class);
    private final RegionalPlacementRepository repository = mock(RegionalPlacementRepository.class);
    private final AttemptLifecycleRepository lifecycleRepository = mock(AttemptLifecycleRepository.class);
    private final Instant now = Instant.parse("2026-06-20T12:00:00Z");
    private final RegionalPlacementServiceImpl service = new RegionalPlacementServiceImpl(
            workerRegistry,
            new ResourceManager(),
            localPlacementPolicy,
            repository,
            lifecycleRepository,
            Clock.fixed(now, ZoneOffset.UTC)
    );

    @Test
    void choosesWorkerFromLiveClusterSnapshotsAndDelegatesAssignment() {
        PlaceAttemptCommand command = command();
        WorkerSnapshot worker = worker(command.clusterId(), command.region(), 2, 2048);
        WorkerPlacementRequest expectedRequest = WorkerPlacementRequest.from(command);
        when(workerRegistry.liveSnapshotsForCluster(command.clusterId())).thenReturn(List.of(worker));
        when(localPlacementPolicy.chooseWorker(eq(expectedRequest), eq(List.of(worker))))
                .thenReturn(Optional.of(new WorkerChoice(worker.workerId(), worker.workerName())));
        when(repository.assign(expectedRequest, worker))
                .thenReturn(RegionalPlacementResult.assigned(command.jobId(), command.attemptId(), worker.workerId()));

        RegionalPlacementResult result = service.placeWorker(command);

        assertThat(result.status()).isEqualTo(RegionalPlacementStatus.ASSIGNED);
        verify(repository).assign(expectedRequest, worker);
    }

    @Test
    void doesNotAssignWhenNoWorkerIsEligible() {
        PlaceAttemptCommand command = command();
        when(workerRegistry.liveSnapshotsForCluster(command.clusterId())).thenReturn(List.of());
        when(localPlacementPolicy.chooseWorker(eq(WorkerPlacementRequest.from(command)), eq(List.of())))
                .thenReturn(Optional.empty());

        RegionalPlacementResult result = service.placeWorker(command);

        assertThat(result.status()).isEqualTo(RegionalPlacementStatus.NO_ELIGIBLE_WORKER);
        verify(repository, never()).assign(any(), any());
        verify(lifecycleRepository).recordPlacementRejected(
                command.attemptId(),
                now,
                "No live worker in region eu could fit the placement request."
        );
    }

    private PlaceAttemptCommand command() {
        return new PlaceAttemptCommand(
                UUID.fromString("30000000-0000-0000-0000-000000000001"),
                UUID.fromString("40000000-0000-0000-0000-000000000001"),
                1,
                UUID.fromString("10000000-0000-0000-0000-000000000001"),
                "eu",
                "alpine:latest",
                "echo hello",
                Map.of("MODE", "test"),
                1,
                512,
                null,
                60,
                Map.of("tier", "small")
        );
    }

    private WorkerSnapshot worker(UUID clusterId, String region, int availableCpu, int availableMemoryMb) {
        Instant now = Instant.parse("2026-06-20T12:00:00Z");
        return new WorkerSnapshot(
                UUID.fromString("20000000-0000-0000-0000-000000000001"),
                UUID.fromString("50000000-0000-0000-0000-000000000001"),
                clusterId,
                "worker-eu-a",
                region,
                1,
                WorkerStatus.HEALTHY,
                2,
                2048,
                null,
                availableCpu,
                availableMemoryMb,
                null,
                null,
                Map.of("tier", "small"),
                now,
                now
        );
    }
}
