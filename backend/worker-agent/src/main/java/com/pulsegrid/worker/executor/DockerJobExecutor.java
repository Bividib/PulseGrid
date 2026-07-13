package com.pulsegrid.worker.executor;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.async.ResultCallback;
import com.github.dockerjava.api.command.CreateContainerResponse;
import com.github.dockerjava.api.model.Frame;
import com.github.dockerjava.api.model.HostConfig;
import com.github.dockerjava.core.command.WaitContainerResultCallback;
import com.pulsegrid.common.messaging.commands.RunAttemptCommand;
import com.pulsegrid.common.security.AllowedImagePolicy;
import com.pulsegrid.worker.artifacts.AttemptArtifactPaths;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Service
public class DockerJobExecutor implements JobExecutor {
    private final DockerClient dockerClient;
    private final Clock clock;
    private final AllowedImagePolicy imagePolicy;

    public DockerJobExecutor(DockerClient dockerClient, Clock clock,
            @Value("${pulsegrid.execution.allowed-image-patterns:}") String allowedImages) {
        this.dockerClient = dockerClient;
        this.clock = clock;
        this.imagePolicy = new AllowedImagePolicy(allowedImages);
    }

    @Override
    public ExecutionHandle start(RunAttemptCommand command, AttemptArtifactPaths artifactPaths) {
        if (!imagePolicy.allows(command.image())) {
            throw new IllegalArgumentException("Image is not allowed by worker execution policy.");
        }
        pullImage(command.image());
        CreateContainerResponse container = dockerClient.createContainerCmd(command.image())
                .withCmd("sh", "-lc", command.command())
                .withEnv(environment(command.environment()))
                .withHostConfig(hostConfig(command))
                .withLabels(labels(command))
                .exec();
        dockerClient.startContainerCmd(container.getId()).exec();
        return new ExecutionHandle(command, container.getId(), artifactPaths, clock.instant());
    }

    @Override
    public ExecutionResult await(ExecutionHandle handle, Duration timeout) {
        CompletableFuture<Integer> exitCode = CompletableFuture.supplyAsync(() -> {
            try {
                WaitContainerResultCallback callback = dockerClient
                        .waitContainerCmd(handle.executionId())
                        .exec(new WaitContainerResultCallback());
                return callback.awaitStatusCode();
            } catch (RuntimeException ex) {
                throw ex;
            }
        });

        ExecutionResult result;
        try {
            Integer status = exitCode.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            result = status == 0
                    ? ExecutionResult.succeeded(clock.instant())
                    : ExecutionResult.failed(status, "Container exited with status " + status + ".", clock.instant());
        } catch (TimeoutException ex) {
            exitCode.cancel(true);
            cancel(handle);
            result = ExecutionResult.failed(124, "Attempt exceeded timeout of " + timeout.toSeconds() + " seconds.", clock.instant());
        } catch (Exception ex) {
            result = ExecutionResult.failed(1, "Docker execution failed safely.", clock.instant());
        }
        try {
            copyLogs(handle);
        } catch (RuntimeException ex) {
            if (result.succeeded()) result = ExecutionResult.failed(1, "Container logs could not be captured.", clock.instant());
        } finally {
            removeContainer(handle);
        }
        return result;
    }

    @Override
    public void cancel(ExecutionHandle handle) {
        try {
            dockerClient.stopContainerCmd(handle.executionId()).withTimeout(10).exec();
        } catch (RuntimeException ignored) {
            dockerClient.killContainerCmd(handle.executionId()).exec();
        }
    }

    private void pullImage(String image) {
        try {
            dockerClient.pullImageCmd(image).start().awaitCompletion();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while pulling Docker image " + image + ".", ex);
        }
    }

    private HostConfig hostConfig(RunAttemptCommand command) {
        HostConfig config = HostConfig.newHostConfig()
                .withMemory((long) command.requestedMemoryMb() * 1024L * 1024L)
                .withCpuCount((long) command.requestedCpu());
        return config;
    }

    private List<String> environment(Map<String, String> environment) {
        List<String> values = new ArrayList<>();
        environment.forEach((key, value) -> values.add(key + "=" + value));
        return values;
    }

    private Map<String, String> labels(RunAttemptCommand command) {
        Map<String, String> labels = new LinkedHashMap<>();
        labels.put("pulsegrid.job-id", command.jobId().toString());
        labels.put("pulsegrid.attempt-id", command.attemptId().toString());
        labels.put("pulsegrid.worker-id", command.workerId().toString());
        labels.put("pulsegrid.assignment-generation", Integer.toString(command.assignmentGeneration()));
        return labels;
    }

    private void copyLogs(ExecutionHandle handle) {
        copyLog(handle.executionId(), handle.artifactPaths().stdoutPath(), true);
        copyLog(handle.executionId(), handle.artifactPaths().stderrPath(), false);
    }

    private void removeContainer(ExecutionHandle handle) {
        try {
            dockerClient.removeContainerCmd(handle.executionId())
                    .withForce(true)
                    .withRemoveVolumes(true)
                    .exec();
        } catch (RuntimeException ignored) {
            // The attempt has already reached a terminal state; cleanup can be retried manually by container label.
        }
    }

    private void copyLog(String containerId, java.nio.file.Path target, boolean stdout) {
        try (OutputStream output = Files.newOutputStream(target)) {
            dockerClient.logContainerCmd(containerId)
                    .withStdOut(stdout)
                    .withStdErr(!stdout)
                    .exec(new ResultCallback.Adapter<Frame>() {
                        @Override
                        public void onNext(Frame frame) {
                            try {
                                output.write(frame.getPayload());
                            } catch (IOException ex) {
                                throw new IllegalStateException("Failed to copy Docker log frame.", ex);
                            }
                        }
                    })
                    .awaitCompletion();
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to copy Docker logs for container " + containerId + ".", ex);
        }
    }
}
