package com.pulsegrid.worker.executor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulsegrid.common.messaging.commands.CancelWorkerAttemptCommand;
import com.pulsegrid.common.messaging.commands.RunAttemptCommand;
import com.pulsegrid.worker.artifacts.AttemptArtifactPaths;
import com.pulsegrid.worker.artifacts.LocalArtifactStore;
import com.pulsegrid.worker.config.WorkerProperties;
import com.pulsegrid.worker.events.AttemptLifecyclePublisher;
import com.pulsegrid.worker.observability.WorkerExecutionMetrics;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.task.SyncTaskExecutor;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class WorkerRunCommandServiceTest {
    private static final Instant NOW = Instant.parse("2026-06-20T12:00:00Z");

    @TempDir
    Path tempDir;

    private final AttemptLifecyclePublisher publisher = mock(AttemptLifecyclePublisher.class);
    private final WorkerExecutionMetrics metrics = mock(WorkerExecutionMetrics.class);

    @Test
    void successfulExecutionPublishesStartedAndCompleted() {
        FakeJobExecutor executor = new FakeJobExecutor(ExecutionResult.succeeded(NOW.plusSeconds(2)));
        WorkerRunCommandService service = service(executor);
        RunAttemptCommand command = command();

        service.accept(command);

        verify(publisher).publishStarted(
                eq(command), any(AttemptArtifactPaths.class), eq("execution-1"), eq(NOW));
        verify(publisher).publishCompleted(eq(command), any(AttemptArtifactPaths.class), eq(NOW.plusSeconds(2)));
        verify(publisher, never()).publishFailed(any(), any(), any(), any(), any());
    }

    @Test
    void duplicateCommandDoesNotStartSecondExecution() {
        FakeJobExecutor executor = new FakeJobExecutor(ExecutionResult.succeeded(NOW.plusSeconds(2)));
        WorkerRunCommandService service = service(executor);
        RunAttemptCommand command = command();

        service.accept(command);
        service.accept(command);

        org.assertj.core.api.Assertions.assertThat(executor.startCount()).isEqualTo(1);
    }

    @Test
    void terminalExecutionIsRemovedFromActiveMapButStillDeduplicated() throws Exception {
        FakeJobExecutor executor = new FakeJobExecutor(ExecutionResult.succeeded(NOW.plusSeconds(2)));
        WorkerRunCommandService service = service(executor);
        RunAttemptCommand command = command();

        service.accept(command);

        org.assertj.core.api.Assertions.assertThat(activeExecutionCount(service)).isZero();

        service.accept(command);

        org.assertj.core.api.Assertions.assertThat(executor.startCount()).isEqualTo(1);
        org.assertj.core.api.Assertions.assertThat(activeExecutionCount(service)).isZero();
    }

    @Test
    void rejectedTaskSubmissionDoesNotLeaveActiveExecution() throws Exception {
        WorkerRunCommandService service = service(
                new FakeJobExecutor(ExecutionResult.succeeded(NOW.plusSeconds(2))),
                task -> {
                    throw new IllegalStateException("executor rejected");
                }
        );

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.accept(command()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("executor rejected");

        org.assertj.core.api.Assertions.assertThat(activeExecutionCount(service)).isZero();
    }

    @Test
    void failedExecutionPublishesFailedLifecycleEvent() {
        FakeJobExecutor executor = new FakeJobExecutor(ExecutionResult.failed(2, "Container exited with status 2.", NOW.plusSeconds(2)));
        WorkerRunCommandService service = service(executor);
        RunAttemptCommand command = command();

        service.accept(command);

        verify(publisher).publishStarted(
                eq(command), any(AttemptArtifactPaths.class), eq("execution-1"), eq(NOW));
        verify(publisher).publishFailed(
                eq(command),
                any(AttemptArtifactPaths.class),
                eq(2),
                eq("Container exited with status 2."),
                eq(NOW.plusSeconds(2))
        );
        verify(publisher, never()).publishCompleted(any(), any(), any());
    }

    @Test
    void cancellationBeforeExecutionStartsIsAppliedAfterHandleExists() {
        QueuedTaskExecutor taskExecutor = new QueuedTaskExecutor();
        FakeJobExecutor executor = new FakeJobExecutor(ExecutionResult.failed(143, "Container stopped.", NOW.plusSeconds(2)));
        WorkerRunCommandService service = service(executor, taskExecutor);
        RunAttemptCommand command = command();

        service.accept(command);
        service.cancel(cancelCommand(command));
        taskExecutor.runQueuedTask();

        org.assertj.core.api.Assertions.assertThat(executor.cancelCount()).isEqualTo(1);
        verify(publisher).publishStarted(
                eq(command), any(AttemptArtifactPaths.class), eq("execution-1"), eq(NOW));
        verify(publisher).publishCancelled(
                eq(command),
                any(AttemptArtifactPaths.class),
                eq("user requested cancellation"),
                eq(NOW.plusSeconds(2))
        );
        verify(publisher, never()).publishFailed(any(), any(), any(), any(), any());
        verify(publisher, never()).publishCompleted(any(), any(), any());
    }

    private WorkerRunCommandService service(JobExecutor executor) {
        return service(executor, new SyncTaskExecutor());
    }

    private WorkerRunCommandService service(JobExecutor executor, org.springframework.core.task.TaskExecutor taskExecutor) {
        return new WorkerRunCommandService(
                executor,
                new LocalArtifactStore(properties(), new ObjectMapper().findAndRegisterModules()),
                publisher,
                taskExecutor,
                Clock.fixed(NOW, ZoneOffset.UTC),
                metrics
        );
    }

    private WorkerProperties properties() {
        return new WorkerProperties(
                UUID.fromString("20000000-0000-0000-0000-000000000001"),
                "worker-eu-a",
                "eu",
                2,
                2048,
                null,
                "q.pulsegrid.worker.eu.worker-eu-a",
                tempDir.toString(),
                Map.of("tier", "small")
        );
    }

    private RunAttemptCommand command() {
        return new RunAttemptCommand(
                UUID.fromString("30000000-0000-0000-0000-000000000001"),
                UUID.fromString("40000000-0000-0000-0000-000000000001"),
                1,
                UUID.fromString("20000000-0000-0000-0000-000000000001"),
                "worker-eu-a",
                "eu",
                1,
                "fence-1",
                "alpine:latest",
                "echo hello",
                Map.of("MODE", "test"),
                1,
                512,
                null,
                60
        );
    }

    private CancelWorkerAttemptCommand cancelCommand(RunAttemptCommand command) {
        return new CancelWorkerAttemptCommand(
                command.jobId(),
                command.attemptId(),
                command.attemptNumber(),
                command.workerId(),
                command.workerName(),
                command.region(),
                command.assignmentGeneration(),
                command.fencingToken(),
                "user requested cancellation",
                NOW
        );
    }

    private int activeExecutionCount(WorkerRunCommandService service) throws Exception {
        java.lang.reflect.Field field = WorkerRunCommandService.class.getDeclaredField("executions");
        field.setAccessible(true);
        java.util.Map<?, ?> executions = (java.util.Map<?, ?>) field.get(service);
        return executions.size();
    }

    private static final class FakeJobExecutor implements JobExecutor {
        private final ExecutionResult result;
        private final AtomicInteger starts = new AtomicInteger();
        private final AtomicInteger cancels = new AtomicInteger();

        private FakeJobExecutor(ExecutionResult result) {
            this.result = result;
        }

        @Override
        public ExecutionHandle start(RunAttemptCommand command, AttemptArtifactPaths artifactPaths) {
            starts.incrementAndGet();
            return new ExecutionHandle(command, "execution-1", artifactPaths, NOW);
        }

        @Override
        public ExecutionResult await(ExecutionHandle handle, Duration timeout) {
            return result;
        }

        @Override
        public void cancel(ExecutionHandle handle) {
            cancels.incrementAndGet();
        }

        private int startCount() {
            return starts.get();
        }

        private int cancelCount() {
            return cancels.get();
        }
    }

    private static final class QueuedTaskExecutor implements org.springframework.core.task.TaskExecutor {
        private final AtomicReference<Runnable> task = new AtomicReference<>();

        @Override
        public void execute(Runnable task) {
            this.task.set(task);
        }

        private void runQueuedTask() {
            task.get().run();
        }
    }
}
