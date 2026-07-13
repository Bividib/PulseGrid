package com.pulsegrid.controlplane.cluster.registry;

import com.pulsegrid.common.domain.WorkerStatus;
import com.pulsegrid.common.events.WorkerHeartbeatEvent;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicReference;

@Component
public class WorkerRegistry {
    private final Map<UUID, WorkerSnapshot> workers = new ConcurrentHashMap<>();
    private final WorkerRegistryProperties properties;
    private final Clock clock;

    public WorkerRegistry(
            ConfiguredWorkerCatalog configuredWorkerCatalog,
            WorkerRegistryProperties properties,
            Clock clock
    ) {
        this.properties = properties;
        this.clock = clock;
        configuredWorkerCatalog.findAll().stream()
                .map(WorkerSnapshot::configured)
                .forEach(snapshot -> workers.put(snapshot.workerId(), snapshot));
    }

    public List<WorkerSnapshot> markStaleWorkers() {
        Queue<WorkerSnapshot> stale = new ConcurrentLinkedQueue<>();
        Instant now = clock.instant();

        for (UUID curUuid : workers.keySet()) {
            workers.computeIfPresent(curUuid, (uuid, snapshot) -> {
                if (snapshot.status() == WorkerStatus.HEALTHY
                        && snapshot.receivedAt() != null
                        && isStale(snapshot, now)) {
                    WorkerSnapshot newSnapshot = WorkerSnapshot.withStatus(snapshot, WorkerStatus.SUSPECT);
                    stale.add(newSnapshot);
                    return newSnapshot;
                }
                return snapshot;
            });
        }

        return List.copyOf(stale);
    }

    public WorkerRegistryUpdate recordHeartbeat(WorkerHeartbeatEvent event) {
        AtomicReference<WorkerRegistryUpdate> result = new AtomicReference<>();
        Instant receivedAt = clock.instant();

        workers.compute(event.workerId(), (workerId, current) -> {
            if (current == null) {
                throw new IllegalArgumentException("Heartbeat received from unknown worker " + workerId + ".");
            }
            requireMatchingIdentity(current, event);
            requireValidCapacity(event);

            boolean sameSession = event.workerSessionId().equals(current.workerSessionId());
            boolean currentSessionActive = current.workerSessionId() != null && !isStale(current, receivedAt);
            if ((!sameSession && currentSessionActive)
                    || (sameSession && event.heartbeatSequence() <= current.heartbeatSequence())) {
                result.set(WorkerRegistryUpdate.ignored(current));
                return current;
            }

            WorkerStatus reportedStatus = WorkerStatus.valueOf(event.status());
            WorkerStatus effectiveStatus = current.status() == WorkerStatus.DRAINING
                    ? WorkerStatus.DRAINING
                    : reportedStatus;
            WorkerSnapshot updated = new WorkerSnapshot(
                    current.workerId(),
                    event.workerSessionId(),
                    current.clusterId(),
                    current.workerName(),
                    current.region(),
                    event.heartbeatSequence(),
                    effectiveStatus,
                    current.totalCpu(),
                    current.totalMemoryMb(),
                    current.totalVramMb(),
                    event.availableCpu(),
                    event.availableMemoryMb(),
                    event.availableVramMb(),
                    event.runningAttemptId(),
                    Map.copyOf(event.tags()),
                    event.observedAt(),
                    receivedAt
            );
            result.set(new WorkerRegistryUpdate(true, current.status() != effectiveStatus, updated));
            return updated;
        });

        return result.get();
    }

    public List<WorkerView> list() {
        Instant now = clock.instant();
        return workers.values().stream()
                .map(snapshot -> view(snapshot, now))
                .sorted(Comparator.comparing(WorkerView::region).thenComparing(WorkerView::workerName))
                .toList();
    }

    public List<WorkerView> listForCluster(UUID clusterId) {
        Instant now=clock.instant();
        return workers.values().stream().filter(worker->worker.clusterId().equals(clusterId)).map(worker->view(worker,now))
                .sorted(Comparator.comparing(WorkerView::workerName)).toList();
    }

    public WorkerView view(UUID workerId) { return view(get(workerId),clock.instant()); }

    public List<WorkerSnapshot> liveSnapshotsForCluster(UUID clusterId) {
        Instant now = clock.instant();
        return workers.values().stream()
                .filter(snapshot -> snapshot.clusterId().equals(clusterId))
                .filter(snapshot -> !isStale(snapshot, now))
                .sorted(Comparator.comparing(WorkerSnapshot::region).thenComparing(WorkerSnapshot::workerName))
                .toList();
    }

    public WorkerSnapshot get(UUID workerId) {
        WorkerSnapshot snapshot = workers.get(workerId);
        if (snapshot == null) {
            throw new IllegalArgumentException("Unknown worker " + workerId + ".");
        }
        return snapshot;
    }

    private WorkerView view(WorkerSnapshot snapshot, Instant now) {
        return new WorkerView(
                snapshot.workerId(),
                snapshot.workerSessionId(),
                snapshot.clusterId(),
                snapshot.workerName(),
                snapshot.region(),
                snapshot.heartbeatSequence(),
                snapshot.status(),
                isStale(snapshot, now),
                snapshot.totalCpu(),
                snapshot.totalMemoryMb(),
                snapshot.totalVramMb(),
                snapshot.availableCpu(),
                snapshot.availableMemoryMb(),
                snapshot.availableVramMb(),
                snapshot.runningAttemptId() != null,
                snapshot.tags(),
                snapshot.observedAt(),
                snapshot.receivedAt()
        );
    }

    private void requireMatchingIdentity(WorkerSnapshot configured, WorkerHeartbeatEvent event) {
        if (!configured.workerName().equals(event.workerName())
                || !configured.region().equals(event.region())
                || configured.totalCpu() != event.totalCpu()
                || configured.totalMemoryMb() != event.totalMemoryMb()
                || !java.util.Objects.equals(configured.totalVramMb(), event.totalVramMb())) {
            throw new IllegalArgumentException(
                    "Heartbeat identity or configured capacity does not match worker " + configured.workerId() + "."
            );
        }
    }

    private boolean isStale(WorkerSnapshot snapshot, Instant now) {
        return snapshot.receivedAt() == null
                || !snapshot.receivedAt().plus(properties.getStaleAfter()).isAfter(now);
    }

    private void requireValidCapacity(WorkerHeartbeatEvent event) {
        if (event.heartbeatSequence() < 1
                || event.availableCpu() < 0
                || event.availableCpu() > event.totalCpu()
                || event.availableMemoryMb() < 0
                || event.availableMemoryMb() > event.totalMemoryMb()
                || invalidVram(event.availableVramMb(), event.totalVramMb())) {
            throw new IllegalArgumentException("Heartbeat contains invalid sequence or available capacity.");
        }
    }

    private boolean invalidVram(Integer available, Integer total) {
        if (total == null) {
            return available != null && available != 0;
        }
        return available == null || available < 0 || available > total;
    }
}
