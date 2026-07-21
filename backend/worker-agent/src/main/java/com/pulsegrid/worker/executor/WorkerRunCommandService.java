package com.pulsegrid.worker.executor;

import com.pulsegrid.common.messaging.commands.CancelWorkerAttemptCommand;
import com.pulsegrid.common.messaging.commands.RunAttemptCommand;
import com.pulsegrid.worker.artifacts.ArtifactStore;
import com.pulsegrid.worker.artifacts.AttemptArtifactPaths;
import com.pulsegrid.worker.events.AttemptLifecyclePublisher;
import com.pulsegrid.worker.observability.WorkerExecutionMetrics;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@Service
public class WorkerRunCommandService {
    private static final Logger log = LoggerFactory.getLogger(WorkerRunCommandService.class);
    private static final int TERMINAL_EXECUTION_CACHE_SIZE = 2048;

    private final JobExecutor jobExecutor;
    private final ArtifactStore artifactStore;
    private final AttemptLifecyclePublisher lifecyclePublisher;
    private final TaskExecutor taskExecutor;
    private final Clock clock;
    private final WorkerExecutionMetrics metrics;
    private final ConcurrentMap<UUID, ActiveExecution> executions = new ConcurrentHashMap<>();
    private final Map<UUID, ExecutionFingerprint> terminalExecutions = Collections.synchronizedMap(
            new LinkedHashMap<>(128, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<UUID, ExecutionFingerprint> eldest) {
                    return size() > TERMINAL_EXECUTION_CACHE_SIZE;
                }
            }
    );

    public WorkerRunCommandService(
            JobExecutor jobExecutor,
            ArtifactStore artifactStore,
            AttemptLifecyclePublisher lifecyclePublisher,
            @Qualifier("applicationTaskExecutor")
            TaskExecutor taskExecutor,
            Clock clock,
            WorkerExecutionMetrics metrics
    ) {
        this.jobExecutor = jobExecutor;
        this.artifactStore = artifactStore;
        this.lifecyclePublisher = lifecyclePublisher;
        this.taskExecutor = taskExecutor;
        this.clock = clock;
        this.metrics = metrics;
    }

    public void accept(RunAttemptCommand command) {
        ExecutionFingerprint terminalExecution = terminalExecutions.get(command.attemptId());
        if (terminalExecution != null) {
            terminalExecution.requireSameAssignment(command);
            log.info("Ignoring duplicate run command for terminal attempt {}.", command.attemptId());
            return;
        }

        ActiveExecution candidate = new ActiveExecution(command);
        ActiveExecution existing = executions.putIfAbsent(command.attemptId(), candidate);
        if (existing != null) {
            existing.requireSameAssignment(command);
            log.info("Ignoring duplicate run command for attempt {}.", command.attemptId());
            return;
        }
        try {
            taskExecutor.execute(() -> run(candidate));
        } catch (RuntimeException ex) {
            executions.remove(command.attemptId(), candidate);
            throw ex;
        }
    }

    public void cancel(CancelWorkerAttemptCommand command) {
        ActiveExecution execution = executions.get(command.attemptId());
        if (execution == null) {
            log.warn("Ignoring cancel command for unknown attempt {}.", command.attemptId());
            return;
        }

        Optional<ExecutionHandle> maybeHandle = execution.requestCancel(command);
        maybeHandle.ifPresent(handle -> {
            log.info("Cancelling attempt {} execution {}.", command.attemptId(), handle.executionId());
            jobExecutor.cancel(handle);
        });
    }

    public List<ActiveAttemptSnapshot> activeAttempts() {
        return executions.values().stream()
                .filter(execution -> !execution.terminal)
                .map(ActiveExecution::snapshot)
                .sorted(java.util.Comparator.comparing(ActiveAttemptSnapshot::attemptNumber))
                .toList();
    }

    private void run(ActiveExecution execution) {
        RunAttemptCommand command = execution.command();
        Timer.Sample executionTimer = metrics.executionStarted();
        String metricResult = "start_failed";
        AttemptArtifactPaths paths = null;
        ExecutionHandle handle = null;
        try {
            paths = artifactStore.prepare(command);
            handle = jobExecutor.start(command, paths);
            execution.markStarted(handle);
            artifactStore.writeStartedMetadata(command, paths, handle.executionId(), handle.startedAt());
            lifecyclePublisher.publishStarted(command, paths, handle.executionId(), handle.startedAt());
            if (execution.cancelRequested()) {
                jobExecutor.cancel(handle);
            }

            ExecutionResult result = jobExecutor.await(handle, Duration.ofSeconds(command.timeoutSeconds()));
            if (execution.cancelRequested()) {
                metricResult = "cancelled";
                publishCancelled(
                        command,
                        paths,
                        handle.executionId(),
                        execution.cancellationReason(),
                        handle.startedAt(),
                        result.finishedAt()
                );
            } else if (result.succeeded()) {
                metricResult = "succeeded";
                artifactStore.writeTerminalMetadata(
                        command,
                        paths,
                        handle.executionId(),
                        result.exitCode(),
                        "SUCCEEDED",
                        null,
                        handle.startedAt(),
                        result.finishedAt()
                );
                lifecyclePublisher.publishCompleted(command, paths, result.finishedAt());
            } else {
                metricResult = executionResult(result);
                publishFailure(
                        command,
                        paths,
                        handle.executionId(),
                        result.exitCode(),
                        result.failureReason(),
                        handle.startedAt(),
                        result.finishedAt()
                );
            }
        } catch (Exception ex) {
            metricResult = execution.cancelRequested()
                    ? "cancelled"
                    : handle == null ? "start_failed" : "failed";
            if (handle == null) {
                log.warn("Attempt {} failed before an execution handle was created.", command.attemptId(), ex);
            }
            String executionId = handle == null ? "not-started" : handle.executionId();
            if (paths != null) {
                if (execution.cancelRequested()) {
                    publishCancelled(
                            command,
                            paths,
                            executionId,
                            execution.cancellationReason(),
                            handle == null ? null : handle.startedAt(),
                            clock.instant()
                    );
                } else {
                    publishFailure(
                            command,
                            paths,
                            executionId,
                            null,
                            ex.getMessage(),
                            handle == null ? null : handle.startedAt(),
                            clock.instant()
                    );
                }
            }
        } finally {
            metrics.executionFinished(executionTimer, metricResult);
            execution.markTerminal();
            terminalExecutions.put(command.attemptId(), ExecutionFingerprint.from(command));
            executions.remove(command.attemptId(), execution);
        }
    }

    private String executionResult(ExecutionResult result) {
        String reason = result.failureReason();
        return Integer.valueOf(124).equals(result.exitCode())
                || reason != null && reason.toLowerCase(java.util.Locale.ROOT).contains("timeout")
                ? "timed_out"
                : "failed";
    }

    private void publishFailure(
            RunAttemptCommand command,
            AttemptArtifactPaths paths,
            String executionId,
            Integer exitCode,
            String reason,
            java.time.Instant startedAt,
            java.time.Instant finishedAt
    ) {
        artifactStore.writeTerminalMetadata(command, paths, executionId, exitCode, "FAILED", reason, startedAt, finishedAt);
        lifecyclePublisher.publishFailed(command, paths, exitCode, reason == null ? "Execution failed." : reason, finishedAt);
    }

    private void publishCancelled(
            RunAttemptCommand command,
            AttemptArtifactPaths paths,
            String executionId,
            String reason,
            java.time.Instant startedAt,
            java.time.Instant cancelledAt
    ) {
        String effectiveReason = reason == null || reason.isBlank() ? "Cancellation requested." : reason;
        artifactStore.writeTerminalMetadata(command, paths, executionId, null, "CANCELLED", effectiveReason, startedAt, cancelledAt);
        lifecyclePublisher.publishCancelled(command, paths, effectiveReason, cancelledAt);
    }

    private static final class ActiveExecution {
        private final RunAttemptCommand command;
        private volatile boolean terminal;
        private volatile ExecutionHandle handle;
        private volatile String cancellationReason;

        private ActiveExecution(RunAttemptCommand command) {
            this.command = command;
        }

        private RunAttemptCommand command() {
            return command;
        }

        private void markStarted(ExecutionHandle handle) {
            this.handle = handle;
        }

        private Optional<ExecutionHandle> requestCancel(CancelWorkerAttemptCommand cancelCommand) {
            requireSameAssignment(cancelCommand);
            if (terminal) {
                log.debug("Ignoring cancel command for terminal attempt {}.", cancelCommand.attemptId());
                return Optional.empty();
            }
            this.cancellationReason = cancelCommand.reason();
            return Optional.ofNullable(handle);
        }

        private boolean cancelRequested() {
            return cancellationReason != null;
        }

        private String cancellationReason() {
            return cancellationReason;
        }

        private void markTerminal() {
            this.terminal = true;
        }

        private ActiveAttemptSnapshot snapshot() {
            ExecutionHandle currentHandle = handle;
            return new ActiveAttemptSnapshot(
                    command.jobId(), command.attemptId(), command.attemptNumber(),
                    currentHandle == null ? null : currentHandle.executionId(), command.image(),
                    command.requestedCpu(), command.requestedMemoryMb(), command.requestedVramMb(),
                    currentHandle == null ? null : currentHandle.startedAt());
        }

        private void requireSameAssignment(RunAttemptCommand duplicate) {
            if (!Objects.equals(command.jobId(), duplicate.jobId())
                    || !Objects.equals(command.workerId(), duplicate.workerId())
                    || command.assignmentGeneration() != duplicate.assignmentGeneration()
                    || !Objects.equals(command.fencingToken(), duplicate.fencingToken())) {
                throw new IllegalArgumentException("Attempt " + command.attemptId() + " already has a different execution.");
            }
            if (terminal) {
                log.debug("Duplicate command arrived after terminal execution for attempt {}.", command.attemptId());
            } else if (handle != null) {
                log.debug("Duplicate command arrived while attempt {} is running as {}.", command.attemptId(), handle.executionId());
            }
        }

        private void requireSameAssignment(CancelWorkerAttemptCommand cancelCommand) {
            if (!Objects.equals(command.jobId(), cancelCommand.jobId())
                    || !Objects.equals(command.workerId(), cancelCommand.workerId())
                    || command.attemptNumber() != cancelCommand.attemptNumber()
                    || command.assignmentGeneration() != cancelCommand.assignmentGeneration()
                    || !Objects.equals(command.fencingToken(), cancelCommand.fencingToken())) {
                throw new IllegalArgumentException("Cancel command does not match active attempt " + command.attemptId() + ".");
            }
        }
    }

    public record ActiveAttemptSnapshot(
            UUID jobId,
            UUID attemptId,
            int attemptNumber,
            String executionId,
            String image,
            int requestedCpu,
            int requestedMemoryMb,
            Integer requestedVramMb,
            java.time.Instant startedAt
    ) {
    }

    private record ExecutionFingerprint(
            UUID jobId,
            UUID workerId,
            int assignmentGeneration,
            String fencingToken
    ) {
        private static ExecutionFingerprint from(RunAttemptCommand command) {
            return new ExecutionFingerprint(
                    command.jobId(),
                    command.workerId(),
                    command.assignmentGeneration(),
                    command.fencingToken()
            );
        }

        private void requireSameAssignment(RunAttemptCommand command) {
            if (!Objects.equals(jobId, command.jobId())
                    || !Objects.equals(workerId, command.workerId())
                    || assignmentGeneration != command.assignmentGeneration()
                    || !Objects.equals(fencingToken, command.fencingToken())) {
                throw new IllegalArgumentException("Attempt " + command.attemptId() + " already completed with a different execution.");
            }
        }
    }
}
