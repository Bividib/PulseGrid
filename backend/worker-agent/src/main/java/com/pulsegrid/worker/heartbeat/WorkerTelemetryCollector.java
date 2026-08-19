package com.pulsegrid.worker.heartbeat;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.async.ResultCallback;
import com.github.dockerjava.api.model.CpuStatsConfig;
import com.github.dockerjava.api.model.Statistics;
import com.github.dockerjava.api.model.Version;
import com.pulsegrid.common.events.WorkerActiveAttempt;
import com.pulsegrid.common.events.WorkerSystemInformation;
import com.pulsegrid.worker.executor.WorkerRunCommandService;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

@Component
public class WorkerTelemetryCollector {
    private static final long SNAPSHOT_TIMEOUT_MILLIS = 1500;
    private final WorkerRunCommandService executions;
    private final DockerClient docker;
    private final WorkerSystemInformation systemInformation;

    public WorkerTelemetryCollector(WorkerRunCommandService executions, DockerClient docker) {
        this.executions = executions;
        this.docker = docker;
        this.systemInformation = systemInformation();
    }

    public Snapshot snapshot() {
        List<WorkerActiveAttempt> attempts = executions.activeAttempts().stream()
                .map(value -> new WorkerActiveAttempt(
                        value.jobId(), value.attemptId(), value.attemptNumber(), value.executionId(), value.image(),
                        value.requestedCpu(), value.requestedMemoryMb(), value.requestedVramMb(), value.startedAt()))
                .toList();
        double cpu = 0;
        long memoryBytes = 0;
        for (ContainerUsage usage : containerUsages(attempts)) {
            cpu += usage.cpuPercent();
            memoryBytes += usage.memoryBytes();
        }
        int allocatedCpu = attempts.stream().mapToInt(WorkerActiveAttempt::requestedCpu).sum();
        int allocatedMemory = attempts.stream().mapToInt(WorkerActiveAttempt::requestedMemoryMb).sum();
        int allocatedVram = attempts.stream().mapToInt(value -> value.requestedVramMb() == null ? 0 : value.requestedVramMb()).sum();
        return new Snapshot(attempts, allocatedCpu, allocatedMemory, allocatedVram,
                Math.max(0, cpu), Math.max(0, memoryBytes / (1024L * 1024L)), systemInformation);
    }

    private List<ContainerUsage> containerUsages(List<WorkerActiveAttempt> attempts) {
        List<String> containerIds = attempts.stream()
                .map(WorkerActiveAttempt::executionId)
                .filter(java.util.Objects::nonNull)
                .toList();
        if (containerIds.isEmpty()) return List.of();

        ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
        try {
            List<Future<ContainerUsage>> futures = containerIds.stream()
                    .map(containerId -> executor.submit(() -> containerUsage(containerId)))
                    .toList();
            long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(SNAPSHOT_TIMEOUT_MILLIS);
            List<ContainerUsage> usages = new ArrayList<>(futures.size());
            for (Future<ContainerUsage> future : futures) {
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0) {
                    future.cancel(true);
                    usages.add(ContainerUsage.EMPTY);
                    continue;
                }
                try {
                    usages.add(future.get(remaining, TimeUnit.NANOSECONDS));
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    future.cancel(true);
                    usages.add(ContainerUsage.EMPTY);
                } catch (ExecutionException | TimeoutException exception) {
                    future.cancel(true);
                    usages.add(ContainerUsage.EMPTY);
                }
            }
            return usages;
        } finally {
            executor.shutdownNow();
        }
    }

    private ContainerUsage containerUsage(String containerId) {
        AtomicReference<Statistics> result = new AtomicReference<>();
        try (ResultCallback.Adapter<Statistics> callback = new ResultCallback.Adapter<>() {
            @Override
            public void onNext(Statistics statistics) {
                result.set(statistics);
            }
        }) {
            docker.statsCmd(containerId).withNoStream(true).exec(callback);
            callback.awaitCompletion(SNAPSHOT_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS);
        } catch (Exception ignored) {
            return ContainerUsage.EMPTY;
        }
        Statistics statistics = result.get();
        if (statistics == null) return ContainerUsage.EMPTY;
        return new ContainerUsage(cpuPercent(statistics), value(statistics.getMemoryStats() == null
                ? null : statistics.getMemoryStats().getUsage()));
    }

    private double cpuPercent(Statistics statistics) {
        CpuStatsConfig current = statistics.getCpuStats();
        CpuStatsConfig previous = statistics.getPreCpuStats();
        if (current == null || previous == null || current.getCpuUsage() == null || previous.getCpuUsage() == null) return 0;
        long cpuDelta = value(current.getCpuUsage().getTotalUsage()) - value(previous.getCpuUsage().getTotalUsage());
        long systemDelta = value(current.getSystemCpuUsage()) - value(previous.getSystemCpuUsage());
        long processors = value(current.getOnlineCpus());
        if (processors == 0 && current.getCpuUsage().getPercpuUsage() != null) processors = current.getCpuUsage().getPercpuUsage().size();
        if (cpuDelta <= 0 || systemDelta <= 0 || processors <= 0) return 0;
        return (double) cpuDelta / systemDelta * processors * 100.0;
    }

    private WorkerSystemInformation systemInformation() {
        String hostname = "Unavailable";
        String address = "Unavailable";
        try {
            InetAddress local = InetAddress.getLocalHost();
            hostname = local.getHostName();
            address = local.getHostAddress();
        } catch (Exception ignored) {
        }
        String dockerVersion = "Unavailable";
        String kernel = System.getProperty("os.version", "Unavailable");
        try {
            Version version = docker.versionCmd().exec();
            dockerVersion = text(version.getVersion());
            kernel = text(version.getKernelVersion());
        } catch (RuntimeException ignored) {
        }
        Package agentPackage = WorkerTelemetryCollector.class.getPackage();
        return new WorkerSystemInformation(
                hostname, address, System.getProperty("os.name", "Unavailable"),
                System.getProperty("os.version", "Unavailable"), kernel,
                System.getProperty("os.arch", "Unavailable"), System.getProperty("java.version", "Unavailable"),
                dockerVersion, agentPackage.getImplementationVersion() == null ? "development" : agentPackage.getImplementationVersion());
    }

    private static long value(Long value) {
        return value == null ? 0 : value;
    }

    private static String text(String value) {
        return value == null || value.isBlank() ? "Unavailable" : value;
    }

    public record Snapshot(
            List<WorkerActiveAttempt> activeAttempts,
            int allocatedCpu,
            int allocatedMemoryMb,
            int allocatedVramMb,
            double physicalCpuPercent,
            long physicalMemoryUsedMb,
            WorkerSystemInformation systemInformation
    ) {
    }

    private record ContainerUsage(double cpuPercent, long memoryBytes) {
        private static final ContainerUsage EMPTY = new ContainerUsage(0, 0);
    }
}
