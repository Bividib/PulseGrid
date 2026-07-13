package com.pulsegrid.controlplane.outbox;

import java.util.List;
import java.util.UUID;

public interface OutboxMessageStore {
    List<OutboxMessage> claimDueBatch();

    void markPublished(UUID id);

    void markPublishFailed(UUID id, int priorAttempts, String error);
}
