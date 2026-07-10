package com.pulsegrid.controlplane.cluster;

import java.util.List;

public interface ClusterReader {
    List<ClusterView> list();
}
