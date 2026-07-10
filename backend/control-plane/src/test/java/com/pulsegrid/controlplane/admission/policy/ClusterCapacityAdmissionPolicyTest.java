package com.pulsegrid.controlplane.admission.policy;

import com.pulsegrid.common.domain.RegionMode;
import com.pulsegrid.common.resources.ResourceProfile;
import com.pulsegrid.controlplane.admission.AdmissionViolation;
import com.pulsegrid.controlplane.admission.ClusterCapacity;
import com.pulsegrid.controlplane.admission.ClusterCapacityCatalog;
import com.pulsegrid.controlplane.support.JobSubmissionRequestBuilder;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ClusterCapacityAdmissionPolicyTest {

    @Test
    void anyAcceptsWhenOneClusterFitsTheWholeRequest() {
        ClusterCapacityAdmissionPolicy policy = policy(
                cluster("eu", 2, 2048, null),
                cluster("am", 8, 16384, null)
        );

        assertThat(policy.evaluate(new JobSubmissionRequestBuilder()
                .regionMode(RegionMode.ANY)
                .preferredRegion(null)
                .resources(4, 4096, null)
                .build())).isEmpty();
    }

    @Test
    void preferMayFallBackToAnotherRegion() {
        ClusterCapacityAdmissionPolicy policy = policy(
                cluster("eu", 2, 2048, null),
                cluster("am", 8, 16384, null)
        );

        assertThat(policy.evaluate(new JobSubmissionRequestBuilder()
                .regionMode(RegionMode.PREFER)
                .preferredRegion("eu")
                .resources(4, 4096, null)
                .build())).isEmpty();
    }

    @Test
    void requireCannotFallBackToAnotherRegion() {
        ClusterCapacityAdmissionPolicy policy = policy(
                cluster("eu", 2, 2048, null),
                cluster("am", 8, 16384, null)
        );

        assertThat(policy.evaluate(new JobSubmissionRequestBuilder()
                .regionMode(RegionMode.REQUIRE)
                .preferredRegion("eu")
                .resources(4, 4096, null)
                .build()))
                .extracting(AdmissionViolation::code)
                .containsExactly("CPU_CAPACITY_EXCEEDED", "MEMORY_CAPACITY_EXCEEDED");
    }

    @Test
    void unknownRequiredRegionDoesNotCreateMisleadingCapacityErrors() {
        ClusterCapacityAdmissionPolicy policy = policy(cluster("eu", 8, 16384, null));

        assertThat(policy.evaluate(new JobSubmissionRequestBuilder()
                .regionMode(RegionMode.REQUIRE)
                .preferredRegion("unknown")
                .resources(4, 4096, null)
                .build())).isEmpty();
    }

    @Test
    void positiveVramRequiresGpuCapacity() {
        ClusterCapacityAdmissionPolicy policy = policy(cluster("eu", 8, 16384, null));

        assertThat(policy.evaluate(new JobSubmissionRequestBuilder()
                .resources(1, 512, 1024)
                .build()))
                .extracting(AdmissionViolation::code)
                .containsExactly("VRAM_CAPACITY_EXCEEDED");
    }

    @Test
    void zeroVramDoesNotRequireGpuCapacity() {
        ClusterCapacityAdmissionPolicy policy = policy(cluster("eu", 8, 16384, null));

        assertThat(policy.evaluate(new JobSubmissionRequestBuilder()
                .resources(1, 512, 0)
                .build())).isEmpty();
    }

    @Test
    void rejectsWhenResourcesFitDifferentClustersButNoSingleCluster() {
        ClusterCapacityAdmissionPolicy policy = policy(
                cluster("cpu-rich", 8, 1024, null),
                cluster("memory-rich", 2, 16384, null)
        );

        assertThat(policy.evaluate(new JobSubmissionRequestBuilder()
                .regionMode(RegionMode.ANY)
                .preferredRegion(null)
                .resources(4, 4096, null)
                .build()))
                .extracting(AdmissionViolation::code)
                .containsExactly("RESOURCE_COMBINATION_UNSCHEDULABLE");
    }

    @Test
    void nullConfiguredTotalsAreHandledAsInsufficient() {
        ClusterCapacityAdmissionPolicy policy = policy(
                new ClusterCapacity("unknown", "HEALTHY", new ResourceProfile(null, null, null))
        );

        assertThat(policy.evaluate(new JobSubmissionRequestBuilder()
                .regionMode(RegionMode.ANY)
                .preferredRegion(null)
                .resources(1, 512, null)
                .build()))
                .extracting(AdmissionViolation::code)
                .containsExactly("CPU_CAPACITY_EXCEEDED", "MEMORY_CAPACITY_EXCEEDED");
    }

    @Test
    void clusterStatusDoesNotAffectPermanentAdmissionCapacity() {
        ClusterCapacityAdmissionPolicy policy = policy(
                new ClusterCapacity("eu", "OFFLINE", ResourceProfile.of(8, 16384, null))
        );

        assertThat(policy.evaluate(new JobSubmissionRequestBuilder()
                .resources(4, 4096, null)
                .build())).isEmpty();
    }

    private ClusterCapacityAdmissionPolicy policy(ClusterCapacity... clusters) {
        ClusterCapacityCatalog catalog = () -> List.of(clusters);
        return new ClusterCapacityAdmissionPolicy(catalog);
    }

    private ClusterCapacity cluster(String region, Integer cpu, Integer memoryMb, Integer vramMb) {
        return new ClusterCapacity(region, "HEALTHY", new ResourceProfile(cpu, memoryMb, vramMb));
    }
}
