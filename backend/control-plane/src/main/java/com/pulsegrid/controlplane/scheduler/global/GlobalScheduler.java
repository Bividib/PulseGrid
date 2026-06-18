package com.pulsegrid.controlplane.scheduler.global;

import com.pulsegrid.common.messaging.QueueNames;
import org.springframework.jms.annotation.JmsListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class GlobalScheduler {
    @JmsListener(destination = QueueNames.GLOBAL_SCHEDULER, containerFactory = "jmsListenerContainerFactory")
    public void handleJobQueued(String message) {
        scheduleOneJob();
    }

    @Scheduled(fixedDelayString = "${pulsegrid.scheduler.global-tick-ms:5000}")
    public void tick() {
        scheduleOneJob();
    }

    public void scheduleOneJob() {
        // Milestone 4: select queued job, choose cluster, create attempt, and emit placement command.
    }
}

