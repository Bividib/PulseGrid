package com.pulsegrid.worker.observability;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/** Records worker execution transitions using a fixed, identifier-free result set. */
@Component
public class WorkerExecutionMetrics {
    private static final Set<String> RESULTS = Set.of(
            "succeeded", "failed", "timed_out", "cancelled", "start_failed"
    );

    private final MeterRegistry registry;
    private final AtomicInteger running = new AtomicInteger();

    public WorkerExecutionMetrics(MeterRegistry registry) {
        this.registry = registry;
        registry.gauge("pulsegrid.worker.executions.running", running);
    }

    public Timer.Sample executionStarted() {
        running.incrementAndGet();
        return Timer.start(registry);
    }

    public void executionFinished(Timer.Sample sample, String result) {
        if (!RESULTS.contains(result)) {
            throw new IllegalArgumentException("Unknown worker execution metric result: " + result);
        }
        running.updateAndGet(current -> Math.max(0, current - 1));
        registry.counter("pulsegrid.worker.executions", "result", result).increment();
        sample.stop(Timer.builder("pulsegrid.worker.execution.duration")
                .tag("result", result)
                .register(registry));
    }
}
