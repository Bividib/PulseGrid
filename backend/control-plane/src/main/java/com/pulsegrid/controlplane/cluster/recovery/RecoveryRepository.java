package com.pulsegrid.controlplane.cluster.recovery;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface RecoveryRepository {
    List<UUID> findExpiredActiveAttempts(Instant now, int limit);
}
