package com.pulsegrid.controlplane.admission.policy;

import com.pulsegrid.common.domain.RegionMode;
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
        List<ClusterCapacity> eligibleClusters = eligibleClusters(request);
        if (request.regionMode() == RegionMode.REQUIRE && eligibleClusters.isEmpty()) {
            // RegionAdmissionPolicy owns missing and unknown required-region errors.
            return List.of();
        }
        if (eligibleClusters.stream().anyMatch(cluster -> fits(cluster, request))) {
            return List.of();
        }

        List<AdmissionViolation> violations = new ArrayList<>();
        if (eligibleClusters.stream().noneMatch(cluster -> supportsCpu(cluster, request.requestedCpu()))) {
            violations.add(new AdmissionViolation(
                    "requestedCpu",
                    "CPU_CAPACITY_EXCEEDED",
                    "Requested CPU exceeds every eligible cluster."
            ));
        }
        if (eligibleClusters.stream().noneMatch(cluster -> supportsMemory(cluster, request.requestedMemoryMb()))) {
            violations.add(new AdmissionViolation(
                    "requestedMemoryMb",
                    "MEMORY_CAPACITY_EXCEEDED",
                    "Requested memory exceeds every eligible cluster."
            ));
        }
        if (requiresVram(request)
                && eligibleClusters.stream().noneMatch(cluster -> supportsVram(cluster, request.requestedVramMb()))) {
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
        List<ClusterCapacity> clusters = clusterCapacityCatalog.findAll();
        if (request.regionMode() != RegionMode.REQUIRE) {
            return clusters;
        }

        String requiredRegion = request.preferredRegion();
        if (requiredRegion == null || requiredRegion.isBlank()) {
            return List.of();
        }
        return clusters.stream()
                .filter(cluster -> requiredRegion.equals(cluster.region()))
                .toList();
    }

    private boolean fits(ClusterCapacity cluster, JobSubmissionRequest request) {
        return supportsCpu(cluster, request.requestedCpu())
                && supportsMemory(cluster, request.requestedMemoryMb())
                && (!requiresVram(request) || supportsVram(cluster, request.requestedVramMb()));
    }

    private boolean supportsCpu(ClusterCapacity cluster, int requestedCpu) {
        return cluster.totalCpu() != null && cluster.totalCpu() >= requestedCpu;
    }

    private boolean supportsMemory(ClusterCapacity cluster, int requestedMemoryMb) {
        return cluster.totalMemoryMb() != null && cluster.totalMemoryMb() >= requestedMemoryMb;
    }

    private boolean supportsVram(ClusterCapacity cluster, int requestedVramMb) {
        return cluster.totalVramMb() != null && cluster.totalVramMb() >= requestedVramMb;
    }

    private boolean requiresVram(JobSubmissionRequest request) {
        return request.requestedVramMb() != null && request.requestedVramMb() > 0;
    }
}
