package com.pulsegrid.controlplane.cluster.capacity;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface ClusterCapacitySnapshotRepository {
    List<UUID> findClusterIds();

    ClusterCapacityLoad load(UUID clusterId);

    void persist(ClusterCapacitySnapshot snapshot, Instant reportedAt);
}
