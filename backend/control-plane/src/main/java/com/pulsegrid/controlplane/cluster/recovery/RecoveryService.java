package com.pulsegrid.controlplane.cluster.recovery;

import com.pulsegrid.controlplane.cluster.regional.AttemptLifecycleRepository;
import com.pulsegrid.controlplane.cluster.regional.AttemptLifecycleResult;
import com.pulsegrid.controlplane.observability.PulseGridTransitionMetrics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Service
public class RecoveryService {
    private static final Logger log = LoggerFactory.getLogger(RecoveryService.class);
    private static final int DEFAULT_BATCH_SIZE = 100;

    private final RecoveryRepository recoveryRepository;
    private final AttemptLifecycleRepository attemptLifecycleRepository;
    private final Clock clock;
    private final PulseGridTransitionMetrics metrics;

    public RecoveryService(
            RecoveryRepository recoveryRepository,
            AttemptLifecycleRepository attemptLifecycleRepository,
            Clock clock,
            PulseGridTransitionMetrics metrics
    ) {
        this.recoveryRepository = recoveryRepository;
        this.attemptLifecycleRepository = attemptLifecycleRepository;
        this.clock = clock;
        this.metrics = metrics;
    }

    @Scheduled(fixedDelayString = "${pulsegrid.recovery.sweep-interval-ms:10000}")
    public void sweepExpiredLeasesAndStuckAttempts() {
        Instant now = clock.instant();
        for (UUID attemptId : recoveryRepository.findExpiredActiveAttempts(now, DEFAULT_BATCH_SIZE)) {
            AttemptLifecycleResult result = attemptLifecycleRepository.recordLost(
                    attemptId,
                    now,
                    "Attempt lease expired before the worker reported a terminal result."
            );
            metrics.attemptLost(result);
            log.info("Recovered expired attempt {} with result {}.", attemptId, result);
        }
    }
}
