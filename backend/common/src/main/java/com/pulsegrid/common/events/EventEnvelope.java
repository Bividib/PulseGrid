package com.pulsegrid.common.events;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record EventEnvelope<T>(
        UUID eventId,
        String eventType,
        String version,
        UUID correlationId,
        Instant occurredAt,
        T payload
) {
    public EventEnvelope {
        Objects.requireNonNull(eventId, "eventId");
        eventType = requireText(eventType, "eventType");
        version = requireText(version, "version");
        Objects.requireNonNull(correlationId, "correlationId");
        Objects.requireNonNull(occurredAt, "occurredAt");
        Objects.requireNonNull(payload, "payload");
    }

    public static <T> EventEnvelope<T> of(String eventType, UUID correlationId, T payload) {
        return new EventEnvelope<>(UUID.randomUUID(), eventType, "v1", correlationId, Instant.now(), payload);
    }

    public void requireType(String expectedEventType) {
        if (!eventType.equals(expectedEventType)) {
            throw new IllegalArgumentException(
                    "Expected message type '%s' but received '%s'.".formatted(expectedEventType, eventType)
            );
        }
        if (!"v1".equals(version)) {
            throw new IllegalArgumentException("Unsupported message version: " + version);
        }
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank.");
        }
        return value;
    }
}

