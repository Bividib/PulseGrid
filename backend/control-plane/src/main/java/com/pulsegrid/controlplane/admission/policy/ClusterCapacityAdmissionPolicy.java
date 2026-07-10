package com.pulsegrid.controlplane.admission.policy;

import com.pulsegrid.common.domain.RegionMode;
import com.pulsegrid.common.resources.ResourceProfile;
import com.pulsegrid.controlplane.admission.AdmissionViolation;
import com.pulsegrid.controlplane.admission.ClusterCapacity;
import com.pulsegrid.controlplane.admission.ClusterCapacityCatalog;
import com.pulsegrid.controlplane.api.JobSubmissionRequest;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
@Order(20)
public class ClusterCapacityAdmissionPolicy implements JobAdmissionPolicy {
    private final ClusterCapacityCatalog clusterCapacityCatalog;

    public ClusterCapacityAdmissionPolicy(ClusterCapacityCatalog clusterCapacityCatalog) {
        this.clusterCapacityCatalog = clusterCapacityCatalog;
    }

    @Override
    public List<AdmissionViolation> evaluate(JobSubmissionRequest request) {
        var requestedResources = request.resources();
        List<ClusterCapacity> eligibleClusters = eligibleClusters(request);
        if (request.regionConstraint().mode() == RegionMode.REQUIRE && eligibleClusters.isEmpty()) {
            // RegionAdmissionPolicy owns missing and unknown required-region errors.
            return List.of();
        }
        if (eligibleClusters.stream().anyMatch(cluster -> fits(cluster, requestedResources))) {
            return List.of();
        }

        List<AdmissionViolation> violations = new ArrayList<>();
        if (eligibleClusters.stream().noneMatch(cluster -> cluster.totalResources().supportsCpu(requestedResources.cpu()))) {
            violations.add(new AdmissionViolation(
                    "requestedCpu",
                    "CPU_CAPACITY_EXCEEDED",
                    "Requested CPU exceeds every eligible cluster."
            ));
        }
        if (eligibleClusters.stream().noneMatch(cluster -> cluster.totalResources().supportsMemory(requestedResources.memoryMb()))) {
            violations.add(new AdmissionViolation(
                    "requestedMemoryMb",
                    "MEMORY_CAPACITY_EXCEEDED",
                    "Requested memory exceeds every eligible cluster."
            ));
        }
        if (requestedResources.requiresVram()
                && eligibleClusters.stream().noneMatch(cluster -> cluster.totalResources().supportsVram(requestedResources.vramMb()))) {
            violations.add(new AdmissionViolation(
                    "requestedVramMb",
                    "VRAM_CAPACITY_EXCEEDED",
                    "Requested VRAM exceeds every eligible cluster."
            ));
        }
        if (violations.isEmpty()) {
            violations.add(new AdmissionViolation(
                    "requestedResources",
                    "RESOURCE_COMBINATION_UNSCHEDULABLE",
                    "No single eligible cluster can satisfy the complete resource request."
            ));
        }
        return violations;
    }

    private List<ClusterCapacity> eligibleClusters(JobSubmissionRequest request) {
        var regionConstraint = request.regionConstraint();
        if (regionConstraint.missingRequiredRegion()) {
            return List.of();
        }
        return clusterCapacityCatalog.findAll().stream()
                .filter(cluster -> regionConstraint.allows(cluster.region()))
                .toList();
    }

    private boolean fits(ClusterCapacity cluster, ResourceProfile requestedResources) {
        return cluster.totalResources().fits(requestedResources);
    }
}
