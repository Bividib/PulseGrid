package com.pulsegrid.controlplane.scheduler.global;

import com.pulsegrid.common.messaging.QueueNames;
import com.pulsegrid.controlplane.scheduler.policy.GlobalClusterSelectionPolicy;
import com.pulsegrid.controlplane.scheduler.policy.GlobalJobSelectionPolicy;
import com.pulsegrid.controlplane.observability.PulseGridTransitionMetrics;
import com.pulsegrid.controlplane.scheduler.policy.ClusterCandidate;
import com.pulsegrid.controlplane.scheduler.policy.ClusterChoice;
import com.pulsegrid.controlplane.scheduler.policy.JobCandidate;
import org.springframework.jms.annotation.JmsListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

@Service
public class GlobalScheduler {
    private final GlobalSchedulerRepository schedulerStore;
    private final GlobalJobSelectionPolicy jobSelectionPolicy;
    private final GlobalClusterSelectionPolicy clusterSelectionPolicy;
    private final PulseGridTransitionMetrics metrics;

    public GlobalScheduler(
            GlobalSchedulerRepository schedulerStore,
            GlobalJobSelectionPolicy jobSelectionPolicy,
            GlobalClusterSelectionPolicy clusterSelectionPolicy,
            PulseGridTransitionMetrics metrics
    ) {
        this.schedulerStore = schedulerStore;
        this.jobSelectionPolicy = jobSelectionPolicy;
        this.clusterSelectionPolicy = clusterSelectionPolicy;
        this.metrics = metrics;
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
        try {
            List<JobCandidate> eligibleJobs = schedulerStore.lockEligibleJobs();
            Optional<JobCandidate> job = jobSelectionPolicy.chooseJob(eligibleJobs);
            if (job.isEmpty()) {
                metrics.schedulerNoEligibleJob();
                return false;
            }

            List<ClusterCandidate> candidateClusters = schedulerStore.findCandidateClusters();
            Optional<ClusterChoice> cluster = clusterSelectionPolicy.chooseCluster(job.get(), candidateClusters);
            if (cluster.isEmpty()) {
                metrics.schedulerNoEligibleCluster();
                return false;
            }

            schedulerStore.route(job.get(), cluster.get());
            metrics.schedulerRouted();
            return true;
        } catch (RuntimeException exception) {
            metrics.schedulerFailed();
            throw exception;
        }
    }
}
