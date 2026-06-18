package com.pulsegrid.controlplane.cluster.registry;

import com.pulsegrid.common.events.WorkerHeartbeatEvent;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class WorkerRegistry {
    private final Map<String, WorkerSnapshot> workers = new ConcurrentHashMap<>();

    public void recordHeartbeat(WorkerHeartbeatEvent event) {
        workers.put(event.region() + "/" + event.workerId(), new WorkerSnapshot(
                event.workerId(),
                event.region(),
                event.heartbeatSequence(),
                event.status(),
                event.availableCpu(),
                event.availableMemoryMb(),
                event.availableVramMb(),
                event.runningAttemptId(),
                event.tags(),
                event.observedAt(),
                Instant.now()
        ));
    }

    public Collection<WorkerSnapshot> list() {
        return workers.values();
    }

    public record WorkerSnapshot(
            String workerId,
            String region,
            long heartbeatSequence,
            String status,
            int availableCpu,
            int availableMemoryMb,
            Integer availableVramMb,
            String runningAttemptId,
            Map<String, String> tags,
            Instant observedAt,
            Instant receivedAt
    ) {
    }
}

