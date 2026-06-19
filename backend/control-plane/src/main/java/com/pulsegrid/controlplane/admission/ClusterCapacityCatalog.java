package com.pulsegrid.controlplane.admission;

import java.util.List;

public interface ClusterCapacityCatalog {
    List<ClusterCapacity> findAll();
}
