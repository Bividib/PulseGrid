package com.pulsegrid.controlplane.cluster.recovery;

import java.time.Duration;

public interface RetryBackoffPolicy {
    Duration delayForRetry(int nextRetryCount);
}
