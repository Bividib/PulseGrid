package com.pulsegrid.controlplane.cluster.registry;

import java.util.List;

public interface ConfiguredWorkerCatalog {
    List<ConfiguredWorker> findAll();
}
