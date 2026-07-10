package com.pulsegrid.controlplane.admission.policy;

import com.pulsegrid.common.domain.RegionMode;
import com.pulsegrid.common.resources.ResourceProfile;
import com.pulsegrid.controlplane.admission.AdmissionViolation;
import com.pulsegrid.controlplane.admission.ClusterCapacity;
import com.pulsegrid.controlplane.admission.ClusterCapacityCatalog;
import com.pulsegrid.controlplane.support.JobSubmissionRequestBuilder;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class RegionAdmissionPolicyTest {

    @Test
    void requireRejectsMissingAndBlankRegions() {
        RegionAdmissionPolicy policy = new RegionAdmissionPolicy(catalog(euCluster()));

        assertThat(policy.evaluate(new JobSubmissionRequestBuilder()
                .regionMode(RegionMode.REQUIRE)
                .preferredRegion(null)
                .build()))
                .extracting(AdmissionViolation::code)
                .containsExactly("PREFERRED_REGION_REQUIRED");
        assertThat(policy.evaluate(new JobSubmissionRequestBuilder()
                .regionMode(RegionMode.REQUIRE)
                .preferredRegion("   ")
                .build()))
                .extracting(AdmissionViolation::code)
                .containsExactly("PREFERRED_REGION_REQUIRED");
    }

    @Test
    void anyAndPreferAllowMissingRegion() {
        RegionAdmissionPolicy policy = new RegionAdmissionPolicy(catalog(euCluster()));

        assertThat(policy.evaluate(new JobSubmissionRequestBuilder()
                .regionMode(RegionMode.ANY)
                .preferredRegion(null)
                .build())).isEmpty();
        assertThat(policy.evaluate(new JobSubmissionRequestBuilder()
                .regionMode(RegionMode.PREFER)
                .preferredRegion("")
                .build())).isEmpty();
    }

    @Test
    void rejectsUnknownSuppliedRegion() {
        RegionAdmissionPolicy policy = new RegionAdmissionPolicy(catalog(euCluster()));

        assertThat(policy.evaluate(new JobSubmissionRequestBuilder()
                .preferredRegion("moon-1")
                .build()))
                .extracting(AdmissionViolation::code)
                .containsExactly("UNKNOWN_REGION");
    }

    @Test
    void acceptsKnownRegion() {
        RegionAdmissionPolicy policy = new RegionAdmissionPolicy(catalog(euCluster()));

        assertThat(policy.evaluate(new JobSubmissionRequestBuilder()
                .preferredRegion("eu")
                .build())).isEmpty();
    }

    @Test
    void readsCurrentCatalogForEveryEvaluation() {
        AtomicReference<List<ClusterCapacity>> clusters = new AtomicReference<>(List.of());
        RegionAdmissionPolicy policy = new RegionAdmissionPolicy(clusters::get);
        var request = new JobSubmissionRequestBuilder().preferredRegion("eu").build();

        assertThat(policy.evaluate(request)).isNotEmpty();
        clusters.set(List.of(euCluster()));
        assertThat(policy.evaluate(request)).isEmpty();
    }

    private ClusterCapacityCatalog catalog(ClusterCapacity... clusters) {
        return () -> List.of(clusters);
    }

    private ClusterCapacity euCluster() {
        return new ClusterCapacity("eu", "HEALTHY", ResourceProfile.of(6, 6144, null));
    }
}
