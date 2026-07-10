package com.pulsegrid.controlplane.scheduler.policy;

import com.pulsegrid.common.domain.ClusterStatus;
import com.pulsegrid.common.domain.JobStatus;
import com.pulsegrid.common.domain.RegionMode;
import com.pulsegrid.common.resources.ResourceProfile;
import com.pulsegrid.common.scheduling.RegionConstraint;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class BestFitClusterPolicyTest {
    private final BestFitClusterPolicy policy = new BestFitClusterPolicy();

    @Test
    void rejectsUnhealthyStaleOrInsufficientClusters() {
        JobCandidate job = job(new RegionConstraint(RegionMode.ANY, null), ResourceProfile.of(4, 4096, null));

        assertThat(policy.chooseCluster(job, List.of(
                cluster("00000000-0000-0000-0000-000000000001", "eu", ClusterStatus.OFFLINE, true, 8, 8192, null, 0),
                cluster("00000000-0000-0000-0000-000000000002", "eu", ClusterStatus.HEALTHY, false, 8, 8192, null, 0),
                cluster("00000000-0000-0000-0000-000000000003", "eu", ClusterStatus.HEALTHY, true, 2, 8192, null, 0)
        ))).isEmpty();
    }

    @Test
    void rejectsClusterWhenOnlyAggregateCapacityFits() {
        JobCandidate job = job(new RegionConstraint(RegionMode.ANY, null), ResourceProfile.of(3, 1024, null));

        assertThat(policy.chooseCluster(job, List.of(
                cluster("00000000-0000-0000-0000-000000000001", "eu", ClusterStatus.HEALTHY, true, 6, 6144, null, 2, 2048, null, 0)
        ))).isEmpty();
    }

    @Test
    void requireRegionDoesNotFallBack() {
        JobCandidate job = job(new RegionConstraint(RegionMode.REQUIRE, "eu"), ResourceProfile.of(4, 4096, null));

        assertThat(policy.chooseCluster(job, List.of(
                cluster("00000000-0000-0000-0000-000000000001", "us", ClusterStatus.HEALTHY, true, 8, 8192, null, 0)
        ))).isEmpty();
    }

    @Test
    void preferRegionWinsBeforeFallbackWhenItFits() {
        JobCandidate job = job(new RegionConstraint(RegionMode.PREFER, "eu"), ResourceProfile.of(4, 4096, null));

        assertThat(policy.chooseCluster(job, List.of(
                cluster("00000000-0000-0000-0000-000000000001", "us", ClusterStatus.HEALTHY, true, 5, 5000, null, 0),
                cluster("00000000-0000-0000-0000-000000000002", "eu", ClusterStatus.HEALTHY, true, 8, 8192, null, 0)
        ))).contains(new ClusterChoice(UUID.fromString("00000000-0000-0000-0000-000000000002"), "eu"));
    }

    @Test
    void choosesBestFitByLeastLeftoverResources() {
        JobCandidate job = job(new RegionConstraint(RegionMode.ANY, null), ResourceProfile.of(4, 4096, null));

        assertThat(policy.chooseCluster(job, List.of(
                cluster("00000000-0000-0000-0000-000000000001", "eu", ClusterStatus.HEALTHY, true, 12, 20000, null, 0),
                cluster("00000000-0000-0000-0000-000000000002", "us", ClusterStatus.HEALTHY, true, 6, 6144, null, 0)
        ))).contains(new ClusterChoice(UUID.fromString("00000000-0000-0000-0000-000000000002"), "us"));
    }

    private JobCandidate job(RegionConstraint regionConstraint, ResourceProfile resources) {
        return new JobCandidate(
                UUID.randomUUID(),
                UUID.randomUUID(),
                JobStatus.QUEUED,
                Instant.parse("2026-06-19T12:00:00Z"),
                null,
                0,
                60,
                regionConstraint,
                resources,
                Map.of()
        );
    }

    private ClusterCandidate cluster(
            String clusterId,
            String region,
            ClusterStatus status,
            boolean capacityFresh,
            int cpu,
            int memoryMb,
            Integer vramMb,
            int queueDepth
    ) {
        return new ClusterCandidate(
                UUID.fromString(clusterId),
                region + "-cluster",
                region,
                status,
                capacityFresh,
                ResourceProfile.of(cpu, memoryMb, vramMb),
                ResourceProfile.of(cpu, memoryMb, vramMb),
                queueDepth,
                Map.of(),
                Instant.parse("2026-06-19T12:00:00Z")
        );
    }

    private ClusterCandidate cluster(
            String clusterId,
            String region,
            ClusterStatus status,
            boolean capacityFresh,
            int cpu,
            int memoryMb,
            Integer vramMb,
            int workerCpu,
            int workerMemoryMb,
            Integer workerVramMb,
            int queueDepth
    ) {
        return new ClusterCandidate(
                UUID.fromString(clusterId),
                region + "-cluster",
                region,
                status,
                capacityFresh,
                ResourceProfile.of(cpu, memoryMb, vramMb),
                ResourceProfile.of(workerCpu, workerMemoryMb, workerVramMb),
                queueDepth,
                Map.of(),
                Instant.parse("2026-06-19T12:00:00Z")
        );
    }
}
