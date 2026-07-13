package com.pulsegrid.controlplane.cluster;

import java.util.List;
import java.util.UUID;

public interface ClusterReader {
    List<ClusterView> list();
    ClusterView get(UUID clusterId);
}
