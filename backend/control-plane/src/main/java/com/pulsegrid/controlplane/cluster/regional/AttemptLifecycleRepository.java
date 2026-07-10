package com.pulsegrid.controlplane.cluster.regional;

import com.pulsegrid.common.events.AttemptCancelledEvent;
import com.pulsegrid.common.events.AttemptCompletedEvent;
import com.pulsegrid.common.events.AttemptFailedEvent;
import com.pulsegrid.common.events.AttemptStartedEvent;

import java.time.Instant;
import java.util.UUID;

public interface AttemptLifecycleRepository {
    AttemptLifecycleResult recordStarted(AttemptStartedEvent event);

    AttemptLifecycleResult recordCompleted(AttemptCompletedEvent event);

    AttemptLifecycleResult recordFailed(AttemptFailedEvent event);

    AttemptLifecycleResult recordCancelled(AttemptCancelledEvent event);

    AttemptLifecycleResult recordLost(UUID attemptId, Instant lostAt, String reason);

    AttemptLifecycleResult recordPlacementRejected(UUID attemptId, Instant rejectedAt, String reason);
}
