package com.pulsegrid.worker.executor;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.async.ResultCallback;
import com.github.dockerjava.api.command.CreateContainerResponse;
import com.github.dockerjava.api.model.Frame;
import com.github.dockerjava.api.model.HostConfig;
import com.github.dockerjava.api.model.StreamType;
import com.github.dockerjava.core.command.WaitContainerResultCallback;
import com.pulsegrid.common.messaging.commands.RunAttemptCommand;
import com.pulsegrid.common.security.AllowedImagePolicy;
import com.pulsegrid.worker.artifacts.AttemptArtifactPaths;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

@Service
public class DockerJobExecutor implements JobExecutor {
    private final DockerClient dockerClient;
    private final Clock clock;
    private final AllowedImagePolicy imagePolicy;
    private final Map<String, LiveLogCapture> liveLogCaptures = new ConcurrentHashMap<>();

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
        try {
            dockerClient.startContainerCmd(container.getId()).exec();
            startLiveLogCapture(container.getId(), artifactPaths);
        } catch (RuntimeException exception) {
            removeContainer(container.getId());
            throw exception;
        }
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
            finishLiveLogCapture(handle.executionId());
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

    private void removeContainer(ExecutionHandle handle) {
        removeContainer(handle.executionId());
    }

    private void removeContainer(String containerId) {
        try {
            dockerClient.removeContainerCmd(containerId)
                    .withForce(true)
                    .withRemoveVolumes(true)
                    .exec();
        } catch (RuntimeException ignored) {
            // The attempt has already reached a terminal state; cleanup can be retried manually by container label.
        }
    }

    private void startLiveLogCapture(String containerId, AttemptArtifactPaths paths) {
        LiveLogCapture capture = new LiveLogCapture(paths);
        liveLogCaptures.put(containerId, capture);
        try {
            dockerClient.logContainerCmd(containerId)
                    .withStdOut(true)
                    .withStdErr(true)
                    .withFollowStream(true)
                    .exec(capture);
        } catch (RuntimeException exception) {
            liveLogCaptures.remove(containerId, capture);
            capture.closeOutputs();
            throw exception;
        }
    }

    private void finishLiveLogCapture(String containerId) {
        LiveLogCapture capture = liveLogCaptures.remove(containerId);
        if (capture == null) {
            throw new IllegalStateException("Live log capture was not started for container " + containerId + ".");
        }
        try {
            if (!capture.awaitCompletion(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out while finalising logs for container " + containerId + ".");
            }
            capture.requireSuccessful();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while finalising logs for container " + containerId + ".", exception);
        } finally {
            capture.closeOutputs();
        }
    }

    private static final class LiveLogCapture extends ResultCallback.Adapter<Frame> {
        private final OutputStream stdout;
        private final OutputStream stderr;
        private final AtomicBoolean closed = new AtomicBoolean();
        private volatile Throwable failure;

        private LiveLogCapture(AttemptArtifactPaths paths) {
            OutputStream openedStdout = null;
            try {
                openedStdout = Files.newOutputStream(
                        paths.stdoutPath(), StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING);
                OutputStream openedStderr = Files.newOutputStream(
                        paths.stderrPath(), StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING);
                stdout = openedStdout;
                stderr = openedStderr;
            } catch (IOException exception) {
                if (openedStdout != null) {
                    try {
                        openedStdout.close();
                    } catch (IOException closeException) {
                        exception.addSuppressed(closeException);
                    }
                }
                throw new IllegalStateException("Failed to open live attempt logs.", exception);
            }
        }

        @Override
        public void onNext(Frame frame) {
            try {
                OutputStream target = frame.getStreamType() == StreamType.STDERR ? stderr : stdout;
                target.write(frame.getPayload());
                target.flush();
            } catch (IOException exception) {
                failure = exception;
                throw new IllegalStateException("Failed to write a live Docker log frame.", exception);
            }
        }

        @Override
        public void onError(Throwable throwable) {
            failure = throwable;
            closeOutputs();
            super.onError(throwable);
        }

        @Override
        public void onComplete() {
            closeOutputs();
            super.onComplete();
        }

        private void requireSuccessful() {
            if (failure != null) {
                throw new IllegalStateException("Live Docker log capture failed.", failure);
            }
        }

        private void closeOutputs() {
            if (!closed.compareAndSet(false, true)) {
                return;
            }
            try {
                stdout.close();
            } catch (IOException exception) {
                failure = exception;
            }
            try {
                stderr.close();
            } catch (IOException exception) {
                failure = exception;
            }
        }
    }
}
