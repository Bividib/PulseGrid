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

class SpreadClusterPolicyTest {
    private final SpreadClusterPolicy policy = new SpreadClusterPolicy();

    @Test
    void choosesFeasibleClusterWithMostPostPlacementCapacity() {
        JobCandidate job = job(new RegionConstraint(RegionMode.ANY, null));

        assertThat(policy.chooseCluster(job, List.of(
                cluster("00000000-0000-0000-0000-000000000001", "eu", 6, 6144),
                cluster("00000000-0000-0000-0000-000000000002", "us", 12, 12288)
        ))).contains(new ClusterChoice(UUID.fromString("00000000-0000-0000-0000-000000000002"), "us"));
    }

    @Test
    void preferredRegionStillWinsAndIneligibleClustersAreRejected() {
        JobCandidate job = job(new RegionConstraint(RegionMode.PREFER, "eu"));

        assertThat(policy.chooseCluster(job, List.of(
                cluster("00000000-0000-0000-0000-000000000001", "eu", 6, 6144),
                cluster("00000000-0000-0000-0000-000000000002", "us", 20, 20000),
                new ClusterCandidate(UUID.fromString("00000000-0000-0000-0000-000000000003"), "offline", "eu",
                        ClusterStatus.OFFLINE, true, ResourceProfile.of(30, 30000, null),
                        ResourceProfile.of(30, 30000, null), 0, Map.of(), Instant.parse("2026-06-19T12:00:00Z"))
        ))).contains(new ClusterChoice(UUID.fromString("00000000-0000-0000-0000-000000000001"), "eu"));
    }

    private JobCandidate job(RegionConstraint regionConstraint) {
        return new JobCandidate(UUID.randomUUID(), UUID.randomUUID(), JobStatus.QUEUED,
                Instant.parse("2026-06-19T12:00:00Z"), null, 0, 60, regionConstraint,
                ResourceProfile.of(4, 4096, null), Map.of());
    }

    private ClusterCandidate cluster(String id, String region, int cpu, int memoryMb) {
        ResourceProfile resources = ResourceProfile.of(cpu, memoryMb, null);
        return new ClusterCandidate(UUID.fromString(id), region + "-cluster", region, ClusterStatus.HEALTHY,
                true, resources, resources, 0, Map.of(), Instant.parse("2026-06-19T12:00:00Z"));
    }
}
