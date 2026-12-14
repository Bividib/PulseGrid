package com.pulsegrid.controlplane.cluster.configuration;

import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import java.util.List;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class LocalWorkerProcessService {
    private final Path workerJar;
    private final Path runtimeDirectory;
    private final String artifactRoot;
    private final Map<UUID, Process> launched = new ConcurrentHashMap<>();

    public LocalWorkerProcessService(
            @Value("${pulsegrid.local-topology.worker-jar:}") String workerJar,
            @Value("${pulsegrid.local-topology.runtime-directory:.pulsegrid}") String runtimeDirectory,
            @Value("${pulsegrid.artifacts.root:./data/artifacts}") String artifactRoot) {
        this.workerJar = workerJar == null || workerJar.isBlank() ? null : Path.of(workerJar).toAbsolutePath().normalize();
        this.runtimeDirectory = Path.of(runtimeDirectory).toAbsolutePath().normalize();
        this.artifactRoot = Path.of(artifactRoot).toAbsolutePath().normalize().toString();
    }

    public synchronized void start(LocalTopology.WorkerDefinition worker, String region) {
        if (workerJar == null || !Files.isRegularFile(workerJar)) {
            throw new IllegalStateException("The local worker-agent JAR is not configured or does not exist.");
        }
        Process existing = launched.get(worker.id());
        if (existing != null && existing.isAlive()) return;
        launch(worker, region);
    }

    private void launch(LocalTopology.WorkerDefinition worker, String region) {
        Process process = null;
        try {
            Files.createDirectories(runtimeDirectory.resolve("pids"));
            Files.createDirectories(runtimeDirectory.resolve("logs"));
            ProcessBuilder builder = new ProcessBuilder("java", "-jar", workerJar.toString());
            builder.directory(workerJar.getParent().getParent().getParent().toFile());
            Map<String, String> environment = builder.environment();
            environment.put("WORKER_ID", worker.id().toString());
            environment.put("WORKER_NAME", worker.name());
            environment.put("CLUSTER_REGION", region);
            environment.put("WORKER_CPU", String.valueOf(worker.cpu()));
            environment.put("WORKER_MEMORY_MB", String.valueOf(worker.memoryMb()));
            environment.put("WORKER_VRAM_MB", String.valueOf(worker.vramMb()));
            environment.put("SOLACE_HOST", environment.getOrDefault("SOLACE_HOST", "tcp://localhost:55555"));
            environment.put("SOLACE_VPN", environment.getOrDefault("SOLACE_VPN", "pulsegrid"));
            environment.put("SOLACE_USERNAME", "pulsegrid-worker");
            environment.put("SOLACE_PASSWORD", "pulsegrid-worker");
            environment.put("PULSEGRID_MESSAGING_JMS_ENABLED", "true");
            environment.put("PULSEGRID_WORKER_ARTIFACT_ROOT", artifactRoot);
            builder.redirectOutput(runtimeDirectory.resolve("logs").resolve(worker.name() + ".out.log").toFile());
            builder.redirectError(runtimeDirectory.resolve("logs").resolve(worker.name() + ".err.log").toFile());
            process = builder.start();
            launched.put(worker.id(), process);
            Instant startedAt = process.info().startInstant()
                    .orElseThrow(() -> new IOException("The worker process start time is unavailable."));
            Files.writeString(pidFile(worker.name()), String.valueOf(process.pid()));
            Files.writeString(identityFile(worker.name()), startedAt.toString());
            Process started = process;
            started.onExit().thenAccept(exited -> handleExit(worker, region, exited));
        } catch (IOException exception) {
            if (process != null) {
                launched.remove(worker.id(), process);
                terminateTree(process.toHandle());
            }
            try {
                deleteProcessIdentity(worker.name());
            } catch (IOException cleanupFailure) {
                exception.addSuppressed(cleanupFailure);
            }
            throw new IllegalStateException("Could not start worker " + worker.name() + ".", exception);
        }
    }

    private synchronized void handleExit(LocalTopology.WorkerDefinition worker, String region, Process exited) {
        if (launched.get(worker.id()) != exited) return;
        if (exited.exitValue() == 42) {
            launch(worker, region);
            return;
        }
        launched.remove(worker.id(), exited);
        try {
            deleteProcessIdentity(worker.name());
        } catch (IOException ignored) {
            // Process liveness is authoritative; a stale pid file is ignored by isRunning.
        }
    }

    public synchronized void stop(UUID workerId, String workerName) {
        stopProcess(workerId, workerName, true);
    }

    public synchronized void kill(UUID workerId, String workerName) {
        forceRemoveWorkerContainers(workerId);
        stopProcess(workerId, workerName, false);
    }

    public synchronized boolean isRunning(UUID workerId, String workerName) {
        Process process = launched.get(workerId);
        if (process != null) return process.isAlive();
        Path pidFile = pidFile(workerName);
        try {
            if (!Files.exists(pidFile)) return false;
            long pid = Long.parseLong(Files.readString(pidFile).trim());
            return ProcessHandle.of(pid).filter(ProcessHandle::isAlive)
                    .filter(handle -> identityMatches(handle, workerName)).isPresent();
        } catch (IOException | NumberFormatException ignored) {
            return false;
        }
    }

    public synchronized LogTail logs(String workerName, int maximumLines) {
        int limit = Math.min(Math.max(maximumLines, 1), 500);
        List<String> stdout = tail(runtimeDirectory.resolve("logs").resolve(workerName + ".out.log"), limit);
        List<String> stderr = tail(runtimeDirectory.resolve("logs").resolve(workerName + ".err.log"), limit);
        return new LogTail(stdout, stderr);
    }

    private void stopProcess(UUID workerId, String workerName, boolean deleteLogs) {
        Process process = launched.remove(workerId);
        if (process == null) {
            Path pidFile = pidFile(workerName);
            try {
                if (Files.exists(pidFile)) {
                    long pid = Long.parseLong(Files.readString(pidFile).trim());
                    ProcessHandle.of(pid).filter(ProcessHandle::isAlive)
                            .filter(handle -> identityMatches(handle, workerName))
                            .ifPresent(this::terminateTree);
                }
            } catch (IOException | NumberFormatException ignored) {
                // A stale pid file is cleaned below.
            }
        } else {
            terminateTree(process.toHandle());
        }
        try {
            deleteProcessIdentity(workerName);
            if (deleteLogs) {
                Files.deleteIfExists(runtimeDirectory.resolve("logs").resolve(workerName + ".out.log"));
                Files.deleteIfExists(runtimeDirectory.resolve("logs").resolve(workerName + ".err.log"));
            }
        } catch (IOException exception) {
            throw new IllegalStateException("Worker stopped, but its local runtime files could not be cleaned.", exception);
        }
    }

    private void forceRemoveWorkerContainers(UUID workerId) {
        try {
            Process listed = new ProcessBuilder("docker", "ps", "-q", "--filter",
                    "label=pulsegrid.worker-id=" + workerId).redirectErrorStream(true).start();
            List<String> containers = listed.inputReader().lines().map(String::trim).filter(value -> !value.isBlank()).toList();
            if (listed.waitFor() != 0 || containers.isEmpty()) return;
            List<String> command = new ArrayList<>();
            command.add("docker");
            command.add("rm");
            command.add("-f");
            command.addAll(containers);
            new ProcessBuilder(command).redirectErrorStream(true).start().waitFor();
        } catch (IOException ignored) {
            // The worker process is still terminated; lease recovery handles any orphaned attempt.
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private List<String> tail(Path path, int limit) {
        if (!Files.isRegularFile(path)) return List.of();
        try {
            List<String> lines = Files.readAllLines(path);
            return List.copyOf(lines.subList(Math.max(0, lines.size() - limit), lines.size()));
        } catch (IOException ignored) {
            return List.of();
        }
    }

    private Path pidFile(String workerName) {
        return runtimeDirectory.resolve("pids").resolve(workerName + ".pid");
    }

    private Path identityFile(String workerName) {
        return runtimeDirectory.resolve("pids").resolve(workerName + ".pid.started");
    }

    private boolean identityMatches(ProcessHandle handle, String workerName) {
        try {
            if (!Files.isRegularFile(identityFile(workerName))) return false;
            Instant expected = Instant.parse(Files.readString(identityFile(workerName)).trim());
            return handle.info().startInstant().map(expected::equals).orElse(false);
        } catch (IOException | RuntimeException ignored) {
            return false;
        }
    }

    private void deleteProcessIdentity(String workerName) throws IOException {
        Files.deleteIfExists(pidFile(workerName));
        Files.deleteIfExists(identityFile(workerName));
    }

    private void terminateTree(ProcessHandle root) {
        root.descendants().forEach(ProcessHandle::destroyForcibly);
        root.destroy();
        if (root.isAlive()) root.destroyForcibly();
    }

    @PreDestroy
    void stopLaunchedChildren() {
        launched.values().stream().filter(Process::isAlive).forEach(process -> terminateTree(process.toHandle()));
    }

    public record LogTail(List<String> stdout, List<String> stderr) {
    }
}
