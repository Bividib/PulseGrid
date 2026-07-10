package com.pulsegrid.controlplane.projection;

import java.time.Instant;
import java.util.UUID;

public record JobEventCursor(UUID eventId, Instant createdAt) {
}
