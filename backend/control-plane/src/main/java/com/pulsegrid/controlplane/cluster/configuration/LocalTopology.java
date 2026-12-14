package com.pulsegrid.controlplane.cluster.configuration;

import java.util.List;
import java.util.UUID;

public record LocalTopology(List<ClusterDefinition> clusters, List<WorkerDefinition> workers) {
    public record ClusterDefinition(
            UUID id, String name, String region, String description,
            int cpu, int memoryMb, int vramMb) {}

    public record WorkerDefinition(
            UUID id, UUID clusterId, String name, int cpu, int memoryMb, int vramMb,
            String notes, boolean routingEnabled, boolean active) {}
}
