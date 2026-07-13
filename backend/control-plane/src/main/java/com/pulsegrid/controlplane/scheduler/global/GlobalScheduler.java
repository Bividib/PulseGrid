package com.pulsegrid.controlplane.scheduler.global;

import com.pulsegrid.common.messaging.QueueNames;
import com.pulsegrid.controlplane.scheduler.policy.GlobalClusterSelectionPolicy;
import com.pulsegrid.controlplane.scheduler.policy.GlobalJobSelectionPolicy;
import org.springframework.jms.annotation.JmsListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GlobalScheduler {
    private final GlobalSchedulerRepository schedulerStore;
    private final GlobalJobSelectionPolicy jobSelectionPolicy;
    private final GlobalClusterSelectionPolicy clusterSelectionPolicy;

    public GlobalScheduler(
            GlobalSchedulerRepository schedulerStore,
            GlobalJobSelectionPolicy jobSelectionPolicy,
            GlobalClusterSelectionPolicy clusterSelectionPolicy
    ) {
        this.schedulerStore = schedulerStore;
        this.jobSelectionPolicy = jobSelectionPolicy;
        this.clusterSelectionPolicy = clusterSelectionPolicy;
    }

    @JmsListener(destination = QueueNames.GLOBAL_SCHEDULER, containerFactory = "jmsListenerContainerFactory")
    @Transactional
    public void handleJobQueued(String message) {
        scheduleOneJob();
    }

    @Scheduled(fixedDelayString = "${pulsegrid.scheduler.global-tick-ms:5000}")
    @Transactional
    public void tick() {
        scheduleOneJob();
    }

    @Transactional
    public boolean scheduleOneJob() {
        return jobSelectionPolicy.chooseJob(schedulerStore.lockEligibleJobs())
                .flatMap(job -> clusterSelectionPolicy.chooseCluster(job, schedulerStore.findCandidateClusters())
                        .map(cluster -> {
                            schedulerStore.route(job, cluster);
                            return true;
                        }))
                .orElse(false);
    }
}
