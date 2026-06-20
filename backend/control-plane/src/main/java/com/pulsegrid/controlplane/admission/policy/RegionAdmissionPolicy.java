package com.pulsegrid.controlplane.admission.policy;

import com.pulsegrid.common.domain.RegionMode;
import com.pulsegrid.controlplane.admission.AdmissionViolation;
import com.pulsegrid.controlplane.admission.ClusterCapacity;
import com.pulsegrid.controlplane.admission.ClusterCapacityCatalog;
import com.pulsegrid.controlplane.api.JobSubmissionRequest;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@Order(10)
public class RegionAdmissionPolicy implements JobAdmissionPolicy {
    private final ClusterCapacityCatalog clusterCapacityCatalog;

    public RegionAdmissionPolicy(ClusterCapacityCatalog clusterCapacityCatalog) {
        this.clusterCapacityCatalog = clusterCapacityCatalog;
    }

    @Override
    public List<AdmissionViolation> evaluate(JobSubmissionRequest request) {
        String preferredRegion = request.preferredRegion();
        boolean regionMissing = preferredRegion == null || preferredRegion.isBlank();

        if (request.regionMode() == RegionMode.REQUIRE && regionMissing) {
            return List.of(new AdmissionViolation(
                    "preferredRegion",
                    "PREFERRED_REGION_REQUIRED",
                    "A preferred region is required when region mode is REQUIRE."
            ));
        }
        if (regionMissing) {
            return List.of();
        }

        boolean knownRegion = clusterCapacityCatalog.findAll().stream()
                .map(ClusterCapacity::region)
                .anyMatch(preferredRegion::equals);

        return knownRegion
                ? List.of()
                : List.of(new AdmissionViolation(
                        "preferredRegion",
                        "UNKNOWN_REGION",
                        "Unknown cluster region."
                ));
    }
}
