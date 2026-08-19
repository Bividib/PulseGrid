package com.pulsegrid.worker.heartbeat;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.async.ResultCallback;
import com.github.dockerjava.api.command.StatsCmd;
import com.github.dockerjava.api.model.Statistics;
import com.pulsegrid.worker.executor.WorkerRunCommandService;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class WorkerTelemetryCollectorTest {
    @Test
    void samplesActiveContainersConcurrently() throws Exception {
        WorkerRunCommandService executions = mock(WorkerRunCommandService.class);
        DockerClient docker = mock(DockerClient.class);
        StatsCmd stats = mock(StatsCmd.class);
        CountDownLatch bothStarted = new CountDownLatch(2);
        AtomicInteger concurrentCalls = new AtomicInteger();
        AtomicInteger maximumConcurrentCalls = new AtomicInteger();

        when(executions.activeAttempts()).thenReturn(List.of(
                attempt("container-a", 1), attempt("container-b", 2)));
        when(docker.statsCmd(anyString())).thenReturn(stats);
        when(stats.withNoStream(true)).thenReturn(stats);
        when(stats.exec(any())).thenAnswer(invocation -> {
            @SuppressWarnings("unchecked")
            ResultCallback<Statistics> callback = invocation.getArgument(0);
            int current = concurrentCalls.incrementAndGet();
            maximumConcurrentCalls.accumulateAndGet(current, Math::max);
            bothStarted.countDown();
            bothStarted.await(1, TimeUnit.SECONDS);
            callback.onComplete();
            concurrentCalls.decrementAndGet();
            return callback;
        });

        WorkerTelemetryCollector.Snapshot snapshot = new WorkerTelemetryCollector(executions, docker).snapshot();

        assertThat(snapshot.activeAttempts()).hasSize(2);
        assertThat(maximumConcurrentCalls).hasValue(2);
    }

    private WorkerRunCommandService.ActiveAttemptSnapshot attempt(String executionId, int number) {
        return new WorkerRunCommandService.ActiveAttemptSnapshot(
                UUID.randomUUID(), UUID.randomUUID(), number, executionId, "python:3.12-slim",
                1, 256, 0, Instant.parse("2026-08-19T12:00:00Z"));
    }
}
