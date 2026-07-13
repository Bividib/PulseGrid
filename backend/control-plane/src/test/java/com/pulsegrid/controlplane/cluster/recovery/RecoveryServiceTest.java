package com.pulsegrid.controlplane.cluster.recovery;

import com.pulsegrid.controlplane.cluster.regional.AttemptLifecycleRepository;
import com.pulsegrid.controlplane.cluster.regional.AttemptLifecycleResult;
import com.pulsegrid.controlplane.observability.PulseGridTransitionMetrics;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RecoveryServiceTest {
    private static final Instant NOW = Instant.parse("2026-06-20T12:00:00Z");
    private static final UUID ATTEMPT_ID = UUID.fromString("40000000-0000-0000-0000-000000000001");

    private final RecoveryRepository recoveryRepository = mock(RecoveryRepository.class);
    private final AttemptLifecycleRepository lifecycleRepository = mock(AttemptLifecycleRepository.class);
    private final PulseGridTransitionMetrics metrics = mock(PulseGridTransitionMetrics.class);
    private final RecoveryService service = new RecoveryService(
            recoveryRepository,
            lifecycleRepository,
            Clock.fixed(NOW, ZoneOffset.UTC),
            metrics
    );

    @Test
    void expiredLeasesAreRecordedAsLostAttempts() {
        when(recoveryRepository.findExpiredActiveAttempts(NOW, 100)).thenReturn(List.of(ATTEMPT_ID));
        when(lifecycleRepository.recordLost(ATTEMPT_ID, NOW, "Attempt lease expired before the worker reported a terminal result."))
                .thenReturn(AttemptLifecycleResult.recorded(UUID.randomUUID(), ATTEMPT_ID, "lost"));

        service.sweepExpiredLeasesAndStuckAttempts();

        verify(lifecycleRepository).recordLost(
                ATTEMPT_ID,
                NOW,
                "Attempt lease expired before the worker reported a terminal result."
        );
    }

    @Test
    void recoverySqlIncludesCancelRequestedJobs() {
        String sql = new com.pulsegrid.controlplane.persistence.SqlLoader(new org.springframework.core.io.DefaultResourceLoader())
                .load("recovery/find-expired-active-attempts.sql");

        assertThat(sql).contains("'CANCEL_REQUESTED'");
    }
}
