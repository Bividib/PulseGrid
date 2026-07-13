package com.pulsegrid.controlplane.cluster.regional;

import com.pulsegrid.common.domain.WorkerStatus;
import com.pulsegrid.common.messaging.commands.PlaceAttemptCommand;
import com.pulsegrid.controlplane.cluster.placement.LocalPlacementPolicy;
import com.pulsegrid.controlplane.cluster.placement.WorkerChoice;
import com.pulsegrid.controlplane.cluster.placement.WorkerPlacementRequest;
import com.pulsegrid.controlplane.cluster.registry.WorkerRegistry;
import com.pulsegrid.controlplane.cluster.registry.WorkerSnapshot;
import com.pulsegrid.controlplane.cluster.resource.ResourceManager;
import com.pulsegrid.controlplane.observability.PulseGridTransitionMetrics;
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
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RegionalPlacementServiceImplTest {
    private final WorkerRegistry workerRegistry = mock(WorkerRegistry.class);
    private final LocalPlacementPolicy localPlacementPolicy = mock(LocalPlacementPolicy.class);
    private final RegionalPlacementRepository repository = mock(RegionalPlacementRepository.class);
    private final AttemptLifecycleRepository lifecycleRepository = mock(AttemptLifecycleRepository.class);
    private final PulseGridTransitionMetrics metrics = mock(PulseGridTransitionMetrics.class);
    private final Instant now = Instant.parse("2026-06-20T12:00:00Z");
    private final RegionalPlacementServiceImpl service = new RegionalPlacementServiceImpl(
            workerRegistry,
            new ResourceManager(),
            localPlacementPolicy,
            repository,
            lifecycleRepository,
            Clock.fixed(now, ZoneOffset.UTC),
            metrics
    );

    @Test
    void choosesWorkerFromLiveClusterSnapshotsAndDelegatesAssignment() {
        PlaceAttemptCommand command = command();
        WorkerSnapshot worker = worker("00000000-0000-0000-0000-000000000001", "worker-eu-a", command.clusterId(), command.region(), 2, 2048);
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
    void retriesNextWorkerWhenDurableAssignmentRejectsFirstChoice() {
        PlaceAttemptCommand command = command();
        WorkerPlacementRequest expectedRequest = WorkerPlacementRequest.from(command);
        WorkerSnapshot staleChoice = worker("00000000-0000-0000-0000-000000000001", "worker-eu-a", command.clusterId(), command.region(), 2, 2048);
        WorkerSnapshot idleChoice = worker("00000000-0000-0000-0000-000000000002", "worker-eu-b", command.clusterId(), command.region(), 2, 2048);
        when(workerRegistry.liveSnapshotsForCluster(command.clusterId())).thenReturn(List.of(staleChoice, idleChoice));
        when(localPlacementPolicy.chooseWorker(eq(expectedRequest), eq(List.of(staleChoice, idleChoice))))
                .thenReturn(Optional.of(new WorkerChoice(staleChoice.workerId(), staleChoice.workerName())));
        when(localPlacementPolicy.chooseWorker(eq(expectedRequest), eq(List.of(idleChoice))))
                .thenReturn(Optional.of(new WorkerChoice(idleChoice.workerId(), idleChoice.workerName())));
        when(repository.assign(expectedRequest, staleChoice)).thenReturn(RegionalPlacementResult.skipped(
                RegionalPlacementStatus.INSUFFICIENT_CAPACITY,
                command.jobId(),
                command.attemptId(),
                staleChoice.workerId(),
                "Worker no longer has enough durable unreserved capacity."
        ));
        when(repository.assign(expectedRequest, idleChoice))
                .thenReturn(RegionalPlacementResult.assigned(command.jobId(), command.attemptId(), idleChoice.workerId()));

        RegionalPlacementResult result = service.placeWorker(command);

        assertThat(result.status()).isEqualTo(RegionalPlacementStatus.ASSIGNED);
        assertThat(result.workerId()).isEqualTo(idleChoice.workerId());
        verify(repository).assign(expectedRequest, staleChoice);
        verify(repository).assign(expectedRequest, idleChoice);
        verify(lifecycleRepository, never()).recordPlacementRejected(any(), any(), any());
    }

    @Test
    void stopsRetryingWhenAssignmentRejectsForStaleCommand() {
        PlaceAttemptCommand command = command();
        WorkerPlacementRequest expectedRequest = WorkerPlacementRequest.from(command);
        WorkerSnapshot worker = worker("00000000-0000-0000-0000-000000000001", "worker-eu-a", command.clusterId(), command.region(), 2, 2048);
        when(workerRegistry.liveSnapshotsForCluster(command.clusterId())).thenReturn(List.of(worker));
        when(localPlacementPolicy.chooseWorker(eq(expectedRequest), eq(List.of(worker))))
                .thenReturn(Optional.of(new WorkerChoice(worker.workerId(), worker.workerName())));
        when(repository.assign(expectedRequest, worker)).thenReturn(RegionalPlacementResult.skipped(
                RegionalPlacementStatus.STALE_COMMAND,
                command.jobId(),
                command.attemptId(),
                worker.workerId(),
                "Placement command no longer matches the current routed attempt."
        ));

        RegionalPlacementResult result = service.placeWorker(command);

        assertThat(result.status()).isEqualTo(RegionalPlacementStatus.STALE_COMMAND);
        verify(repository, times(1)).assign(any(), any());
        verify(localPlacementPolicy, times(1)).chooseWorker(any(), any());
        verify(lifecycleRepository, never()).recordPlacementRejected(any(), any(), any());
    }

    @Test
    void recordsOnePlacementRejectionWhenAllWorkersFailDurableCapacityRecheck() {
        PlaceAttemptCommand command = command();
        WorkerPlacementRequest expectedRequest = WorkerPlacementRequest.from(command);
        WorkerSnapshot first = worker("00000000-0000-0000-0000-000000000001", "worker-eu-a", command.clusterId(), command.region(), 2, 2048);
        WorkerSnapshot second = worker("00000000-0000-0000-0000-000000000002", "worker-eu-b", command.clusterId(), command.region(), 2, 2048);
        when(workerRegistry.liveSnapshotsForCluster(command.clusterId())).thenReturn(List.of(first, second));
        when(localPlacementPolicy.chooseWorker(eq(expectedRequest), eq(List.of(first, second))))
                .thenReturn(Optional.of(new WorkerChoice(first.workerId(), first.workerName())));
        when(localPlacementPolicy.chooseWorker(eq(expectedRequest), eq(List.of(second))))
                .thenReturn(Optional.of(new WorkerChoice(second.workerId(), second.workerName())));
        when(repository.assign(expectedRequest, first)).thenReturn(RegionalPlacementResult.skipped(
                RegionalPlacementStatus.INSUFFICIENT_CAPACITY,
                command.jobId(),
                command.attemptId(),
                first.workerId(),
                "First worker is full."
        ));
        when(repository.assign(expectedRequest, second)).thenReturn(RegionalPlacementResult.skipped(
                RegionalPlacementStatus.INSUFFICIENT_CAPACITY,
                command.jobId(),
                command.attemptId(),
                second.workerId(),
                "Second worker is full."
        ));

        RegionalPlacementResult result = service.placeWorker(command);

        assertThat(result.status()).isEqualTo(RegionalPlacementStatus.INSUFFICIENT_CAPACITY);
        assertThat(result.workerId()).isEqualTo(second.workerId());
        verify(repository).assign(expectedRequest, first);
        verify(repository).assign(expectedRequest, second);
        verify(lifecycleRepository).recordPlacementRejected(
                command.attemptId(),
                now,
                "Second worker is full."
        );
    }

    @Test
    void recordsWorkerUnavailableWithoutRetryingAnotherWorker() {
        PlaceAttemptCommand command = command();
        WorkerPlacementRequest expectedRequest = WorkerPlacementRequest.from(command);
        WorkerSnapshot first = worker("00000000-0000-0000-0000-000000000001", "worker-eu-a", command.clusterId(), command.region(), 2, 2048);
        WorkerSnapshot second = worker("00000000-0000-0000-0000-000000000002", "worker-eu-b", command.clusterId(), command.region(), 2, 2048);
        when(workerRegistry.liveSnapshotsForCluster(command.clusterId())).thenReturn(List.of(first, second));
        when(localPlacementPolicy.chooseWorker(eq(expectedRequest), eq(List.of(first, second))))
                .thenReturn(Optional.of(new WorkerChoice(first.workerId(), first.workerName())));
        when(repository.assign(expectedRequest, first)).thenReturn(RegionalPlacementResult.skipped(
                RegionalPlacementStatus.WORKER_NOT_AVAILABLE,
                command.jobId(),
                command.attemptId(),
                first.workerId(),
                "Chosen worker is no longer durably available."
        ));

        RegionalPlacementResult result = service.placeWorker(command);

        assertThat(result.status()).isEqualTo(RegionalPlacementStatus.WORKER_NOT_AVAILABLE);
        verify(repository, times(1)).assign(any(), any());
        verify(localPlacementPolicy, times(1)).chooseWorker(any(), any());
        verify(lifecycleRepository).recordPlacementRejected(
                command.attemptId(),
                now,
                "Chosen worker is no longer durably available."
        );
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

    private WorkerSnapshot worker(
            String workerId,
            String workerName,
            UUID clusterId,
            String region,
            int availableCpu,
            int availableMemoryMb
    ) {
        Instant now = Instant.parse("2026-06-20T12:00:00Z");
        return new WorkerSnapshot(
                UUID.fromString(workerId),
                UUID.fromString("50000000-0000-0000-0000-000000000001"),
                clusterId,
                workerName,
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
