package com.pulsegrid.controlplane.outbox;

import java.util.UUID;

public record OutboxMessage(
        UUID id,
        UUID correlationId,
        String eventType,
        String topic,
        String payload,
        int publishAttempts
) {
}
