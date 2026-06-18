package com.pulsegrid.common.events;

import java.time.Instant;
import java.util.UUID;

public record EventEnvelope<T>(
        UUID eventId,
        String eventType,
        String version,
        UUID correlationId,
        Instant occurredAt,
        T payload
) {
    public static <T> EventEnvelope<T> of(String eventType, UUID correlationId, T payload) {
        return new EventEnvelope<>(UUID.randomUUID(), eventType, "v1", correlationId, Instant.now(), payload);
    }
}

