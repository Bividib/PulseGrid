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
    private final Map<UUID, WorkerRuntimeTelemetry> telemetry = new ConcurrentHashMap<>();
    private final Map<UUID, RestartFence> restartFences = new ConcurrentHashMap<>();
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
                if (expectsHeartbeat(snapshot.status())
                        && snapshot.receivedAt() != null
                        && isStale(snapshot, now)) {
                    WorkerSnapshot newSnapshot = WorkerSnapshot.withStatus(snapshot, WorkerStatus.UNKNOWN);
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

            RestartFence restartFence = restartFences.get(workerId);
            boolean sameSession = event.workerSessionId().equals(current.workerSessionId());
            boolean currentSessionActive = current.workerSessionId() != null && !isStale(current, receivedAt);
            boolean replacementForRestart = restartFence != null
                    && !java.util.Objects.equals(event.workerSessionId(), restartFence.baselineSessionId());
            boolean startingReplacement = current.status() == WorkerStatus.STARTING;
            if ((!sameSession && currentSessionActive && !replacementForRestart && !startingReplacement)
                    || (sameSession && event.heartbeatSequence() <= current.heartbeatSequence())) {
                result.set(WorkerRegistryUpdate.ignored(current));
                return current;
            }

            WorkerStatus reportedStatus = normalizeReportedStatus(WorkerStatus.valueOf(event.status()));
            boolean heartbeatFromFencedSession = restartFence != null
                    && java.util.Objects.equals(event.workerSessionId(), restartFence.baselineSessionId());
            WorkerStatus effectiveStatus = heartbeatStatus(current, event, reportedStatus,
                    heartbeatFromFencedSession, replacementForRestart);
            if (replacementForRestart) {
                restartFences.remove(workerId, restartFence);
            }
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
            telemetry.put(workerId, new WorkerRuntimeTelemetry(
                    event.activeAttempts(), event.physicalCpuPercent(), event.physicalMemoryUsedMb(),
                    event.sessionStartedAt(), event.systemInformation()));
            result.set(new WorkerRegistryUpdate(true, current.status() != effectiveStatus, updated));
            return updated;
        });

        return result.get();
    }

    public WorkerSnapshot fenceForRestart(UUID workerId, UUID baselineSessionId) {
        return workers.compute(workerId, (id, current) -> {
            if (current == null) {
                throw new IllegalArgumentException("Unknown worker " + workerId + ".");
            }
            restartFences.put(workerId, new RestartFence(baselineSessionId, current.status()));
            return WorkerSnapshot.withStatus(current, WorkerStatus.RESTART_QUEUED);
        });
    }

    public void releaseRestartFence(UUID workerId, UUID baselineSessionId) {
        workers.computeIfPresent(workerId, (id, current) -> {
            RestartFence fence = restartFences.get(workerId);
            if (fence == null
                    || !java.util.Objects.equals(fence.baselineSessionId(), baselineSessionId)
                    || !restartFences.remove(workerId, fence)) {
                return current;
            }
            return WorkerSnapshot.withStatus(current, fence.previousStatus());
        });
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
        WorkerRuntimeTelemetry runtime = telemetry.getOrDefault(snapshot.workerId(), WorkerRuntimeTelemetry.empty());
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
                snapshot.receivedAt(),
                runtime.activeAttempts(),
                runtime.physicalCpuPercent(),
                runtime.physicalMemoryUsedMb(),
                runtime.sessionStartedAt(),
                runtime.systemInformation()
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

    public void addConfigured(ConfiguredWorker worker) {
        WorkerSnapshot configured = WorkerSnapshot.configured(worker);
        WorkerSnapshot previous = workers.putIfAbsent(worker.workerId(), configured);
        if (previous != null) {
            throw new IllegalArgumentException("Worker " + worker.workerName() + " is already registered.");
        }
    }

    public void retire(UUID workerId) {
        WorkerSnapshot worker = get(workerId);
        if (worker.runningAttemptId() != null) {
            throw new IllegalStateException("A worker with an active attempt cannot be removed.");
        }
        workers.remove(workerId);
        telemetry.remove(workerId);
        restartFences.remove(workerId);
    }

    public WorkerSnapshot setRoutingEnabled(UUID workerId, boolean enabled) {
        return workers.compute(workerId, (id, current) -> {
            if (current == null) throw new IllegalArgumentException("Unknown worker " + workerId + ".");
            WorkerStatus status = enabled ? WorkerStatus.STARTING : WorkerStatus.DRAINING;
            return WorkerSnapshot.withStatus(current, status);
        });
    }

    public void markOffline(UUID workerId) {
        workers.compute(workerId, (id, current) -> {
            if (current == null) throw new IllegalArgumentException("Unknown worker " + workerId + ".");
            return WorkerSnapshot.withStatus(current, WorkerStatus.OFFLINE);
        });
    }

    public void markStarting(UUID workerId) {
        workers.compute(workerId, (id, current) -> {
            if (current == null) throw new IllegalArgumentException("Unknown worker " + workerId + ".");
            return WorkerSnapshot.withStatus(current, WorkerStatus.STARTING);
        });
    }

    public void markKilling(UUID workerId) {
        workers.compute(workerId, (id, current) -> {
            if (current == null) throw new IllegalArgumentException("Unknown worker " + workerId + ".");
            return WorkerSnapshot.withStatus(current, WorkerStatus.KILLING);
        });
    }

    public void markKilled(UUID workerId) {
        workers.compute(workerId, (id, current) -> {
            if (current == null) throw new IllegalArgumentException("Unknown worker " + workerId + ".");
            return WorkerSnapshot.withStatus(current, WorkerStatus.KILLED);
        });
    }

    public void markUnknown(UUID workerId) {
        workers.compute(workerId, (id, current) -> {
            if (current == null) throw new IllegalArgumentException("Unknown worker " + workerId + ".");
            return WorkerSnapshot.withStatus(current, WorkerStatus.UNKNOWN);
        });
    }

    private WorkerStatus heartbeatStatus(WorkerSnapshot current, WorkerHeartbeatEvent event,
                                         WorkerStatus reportedStatus, boolean heartbeatFromFencedSession,
                                         boolean replacementForRestart) {
        if (replacementForRestart) return reportedStatus;
        if (heartbeatFromFencedSession) return WorkerStatus.RESTARTING;
        return switch (current.status()) {
            case DRAINING -> event.activeAttempts().isEmpty() && event.runningAttemptId() == null
                    ? WorkerStatus.DRAINED : WorkerStatus.DRAINING;
            case DRAINED -> WorkerStatus.DRAINED;
            case RESTART_QUEUED, RESTARTING -> WorkerStatus.RESTARTING;
            case KILLING, KILLED, OFFLINE -> current.status();
            default -> reportedStatus;
        };
    }

    private WorkerStatus normalizeReportedStatus(WorkerStatus reported) {
        return switch (reported) {
            case HEALTHY, REGISTERED, SUSPECT -> WorkerStatus.READY;
            default -> reported;
        };
    }

    private boolean expectsHeartbeat(WorkerStatus status) {
        return status != WorkerStatus.UNKNOWN && status != WorkerStatus.KILLED && status != WorkerStatus.OFFLINE
                && status != WorkerStatus.KILLING;
    }

    private record RestartFence(UUID baselineSessionId, WorkerStatus previousStatus) {}
}
