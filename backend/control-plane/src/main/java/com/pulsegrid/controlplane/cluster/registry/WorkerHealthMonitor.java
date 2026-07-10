package com.pulsegrid.controlplane.cluster.registry;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class WorkerHealthMonitor {

    private final WorkerRegistry workerRegistry;
    private final WorkerStatusWriter workerStatusWriter;
    
    public WorkerHealthMonitor(WorkerRegistry workerRegistry, WorkerStatusWriter workerStatusWriter) {
        this.workerRegistry = workerRegistry;
        this.workerStatusWriter = workerStatusWriter;
    }

    @Scheduled(fixedDelayString = "${pulsegrid.worker-registry.health-check-interval-ms:1000}")
    public void checkWorkerHealth() {
        workerRegistry.markStaleWorkers()
                .forEach(snapshot -> workerStatusWriter.persistHeartbeat(snapshot, true));
    }
}
