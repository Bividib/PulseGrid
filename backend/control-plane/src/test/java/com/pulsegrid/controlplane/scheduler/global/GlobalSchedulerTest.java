package com.pulsegrid.controlplane.scheduler.global;

import com.pulsegrid.common.domain.JobStatus;
import com.pulsegrid.common.domain.RegionMode;
import com.pulsegrid.common.resources.ResourceProfile;
import com.pulsegrid.common.scheduling.RegionConstraint;
import com.pulsegrid.controlplane.scheduler.policy.ClusterCandidate;
import com.pulsegrid.controlplane.scheduler.policy.ClusterChoice;
import com.pulsegrid.controlplane.scheduler.policy.GlobalClusterSelectionPolicy;
import com.pulsegrid.controlplane.scheduler.policy.GlobalJobSelectionPolicy;
import com.pulsegrid.controlplane.scheduler.policy.JobCandidate;
import com.pulsegrid.controlplane.observability.PulseGridTransitionMetrics;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GlobalSchedulerTest {
    private final GlobalSchedulerRepository schedulerStore = mock(GlobalSchedulerRepository.class);
    private final GlobalJobSelectionPolicy jobSelectionPolicy = mock(GlobalJobSelectionPolicy.class);
    private final GlobalClusterSelectionPolicy clusterSelectionPolicy = mock(GlobalClusterSelectionPolicy.class);
    private final PulseGridTransitionMetrics metrics = mock(PulseGridTransitionMetrics.class);
    private final GlobalScheduler scheduler = new GlobalScheduler(
            schedulerStore,
            jobSelectionPolicy,
            clusterSelectionPolicy,
            metrics
    );

    @Test
    void routesWhenJobAndClusterAreSelected() {
        JobCandidate job = job();
        List<JobCandidate> jobs = List.of(job);
        List<ClusterCandidate> clusters = List.of();
        ClusterChoice cluster = new ClusterChoice(UUID.randomUUID(), "eu");
        when(schedulerStore.lockEligibleJobs()).thenReturn(jobs);
        when(schedulerStore.findCandidateClusters()).thenReturn(clusters);
        when(jobSelectionPolicy.chooseJob(jobs)).thenReturn(Optional.of(job));
        when(clusterSelectionPolicy.chooseCluster(job, clusters)).thenReturn(Optional.of(cluster));

        assertThat(scheduler.scheduleOneJob()).isTrue();

        verify(schedulerStore).route(job, cluster);
    }

    @Test
    void doesNothingWhenNoJobIsEligible() {
        List<JobCandidate> jobs = List.of();
        when(schedulerStore.lockEligibleJobs()).thenReturn(jobs);
        when(jobSelectionPolicy.chooseJob(jobs)).thenReturn(Optional.empty());

        assertThat(scheduler.scheduleOneJob()).isFalse();

        verify(schedulerStore, never()).findCandidateClusters();
    }

    @Test
    void leavesJobQueuedWhenNoClusterIsEligible() {
        JobCandidate job = job();
        List<JobCandidate> jobs = List.of(job);
        List<ClusterCandidate> clusters = List.of();
        when(schedulerStore.lockEligibleJobs()).thenReturn(jobs);
        when(schedulerStore.findCandidateClusters()).thenReturn(clusters);
        when(jobSelectionPolicy.chooseJob(jobs)).thenReturn(Optional.of(job));
        when(clusterSelectionPolicy.chooseCluster(job, clusters)).thenReturn(Optional.empty());

        assertThat(scheduler.scheduleOneJob()).isFalse();

        verify(schedulerStore, never()).route(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    private JobCandidate job() {
        return new JobCandidate(
                UUID.randomUUID(),
                UUID.randomUUID(),
                JobStatus.QUEUED,
                Instant.parse("2026-06-20T12:00:00Z"),
                null,
                0,
                60,
                new RegionConstraint(RegionMode.ANY, null),
                ResourceProfile.of(1, 512, null),
                Map.of()
        );
    }
}
