package com.pulsegrid.worker.events;

import org.springframework.stereotype.Service;

@Service
public class WorkerLifecyclePublisher {
    public void publishStarted(String attemptId, String fencingToken) {
        // Milestone 6: emit attempt started event with fencing token and assignment generation.
    }
}

