package com.pulsegrid.controlplane.cluster.recovery;

import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
public class ExponentialRetryBackoffPolicy implements RetryBackoffPolicy {
    private static final Duration BASE_DELAY = Duration.ofSeconds(5);
    private static final Duration MAX_DELAY = Duration.ofMinutes(5);

    @Override
    public Duration delayForRetry(int nextRetryCount) {
        if (nextRetryCount < 1) {
            throw new IllegalArgumentException("nextRetryCount must be positive.");
        }
        long multiplier = 1L << Math.min(nextRetryCount - 1, 6);
        Duration delay = BASE_DELAY.multipliedBy(multiplier);
        return delay.compareTo(MAX_DELAY) > 0 ? MAX_DELAY : delay;
    }
}
