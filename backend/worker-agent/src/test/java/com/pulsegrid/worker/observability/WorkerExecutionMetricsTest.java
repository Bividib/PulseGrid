package com.pulsegrid.worker.observability;

import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkerExecutionMetricsTest {
    @Test
    void recordsRunningCountResultAndDurationWithoutIdentifierTags() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        WorkerExecutionMetrics metrics = new WorkerExecutionMetrics(registry);

        Timer.Sample succeeded = metrics.executionStarted();
        assertThat(registry.get("pulsegrid.worker.executions.running").gauge().value()).isEqualTo(1);
        metrics.executionFinished(succeeded, "succeeded");

        Timer.Sample timedOut = metrics.executionStarted();
        metrics.executionFinished(timedOut, "timed_out");

        assertThat(registry.get("pulsegrid.worker.executions.running").gauge().value()).isZero();
        assertThat(registry.get("pulsegrid.worker.executions").tag("result", "succeeded").counter().count())
                .isEqualTo(1);
        assertThat(registry.get("pulsegrid.worker.execution.duration").tag("result", "timed_out").timer().count())
                .isEqualTo(1);
        assertThat(registry.getMeters())
                .flatMap(meter -> meter.getId().getTags())
                .allSatisfy(tag -> {
                    assertThat(tag.getKey()).isEqualTo("result");
                    assertThat(tag.getValue()).isIn(
                            "succeeded", "failed", "timed_out", "cancelled", "start_failed"
                    );
                });
    }

    @Test
    void rejectsFreeFormExecutionResults() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        WorkerExecutionMetrics metrics = new WorkerExecutionMetrics(registry);
        Timer.Sample sample = metrics.executionStarted();

        assertThatThrownBy(() -> metrics.executionFinished(sample, "job-1234-user-value"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unknown worker execution metric result");
    }
}
