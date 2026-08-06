package com.pulsegrid.controlplane.cluster.configuration;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Component
public class LocalTopologyStore {
    private final ObjectMapper mapper;
    private final Path path;

    public LocalTopologyStore(
            ObjectMapper mapper,
            @Value("${pulsegrid.local-topology.path:config/local-topology.json}") String path) {
        this.mapper = mapper;
        this.path = Path.of(path).toAbsolutePath().normalize();
    }

    public synchronized LocalTopology read() {
        try {
            return mapper.readValue(path.toFile(), LocalTopology.class);
        } catch (IOException exception) {
            throw new IllegalStateException("Could not read local topology from " + path + ".", exception);
        }
    }

    public synchronized void save(LocalTopology topology) {
        try {
            Files.createDirectories(path.getParent());
            Path temporary = Files.createTempFile(path.getParent(), "local-topology-", ".json");
            mapper.writerWithDefaultPrettyPrinter().writeValue(temporary.toFile(), topology);
            try {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException unsupportedAtomicMove) {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException exception) {
            throw new IllegalStateException("Could not persist local topology to " + path + ".", exception);
        }
    }

    public synchronized void updateCluster(java.util.UUID clusterId, String name, String description) {
        LocalTopology current = read();
        var clusters = new ArrayList<>(current.clusters());
        boolean found = false;
        for (int index = 0; index < clusters.size(); index++) {
            var cluster = clusters.get(index);
            if (cluster.id().equals(clusterId)) {
                clusters.set(index, new LocalTopology.ClusterDefinition(
                        cluster.id(), name, cluster.region(), description,
                        cluster.cpu(), cluster.memoryMb(), cluster.vramMb()));
                found = true;
                break;
            }
        }
        if (!found) throw new IllegalArgumentException("Cluster is missing from the local topology.");
        save(new LocalTopology(List.copyOf(clusters), current.workers()));
    }

    public synchronized void addWorker(LocalTopology.WorkerDefinition worker) {
        LocalTopology current = read();
        var workers = new ArrayList<>(current.workers());
        workers.add(worker);
        save(new LocalTopology(current.clusters(), List.copyOf(workers)));
    }

    public synchronized void removeWorker(UUID workerId) {
        LocalTopology current = read();
        var workers = new ArrayList<>(current.workers());
        if (!workers.removeIf(worker -> worker.id().equals(workerId))) {
            return;
        }
        save(new LocalTopology(current.clusters(), List.copyOf(workers)));
    }

    public synchronized void updateWorker(UUID workerId, java.util.function.UnaryOperator<LocalTopology.WorkerDefinition> update) {
        LocalTopology current = read();
        var workers = new ArrayList<>(current.workers());
        boolean found = false;
        for (int index = 0; index < workers.size(); index++) {
            if (workers.get(index).id().equals(workerId)) {
                workers.set(index, update.apply(workers.get(index)));
                found = true;
                break;
            }
        }
        if (!found) throw new IllegalArgumentException("Worker is missing from the local topology.");
        save(new LocalTopology(current.clusters(), List.copyOf(workers)));
    }
}
