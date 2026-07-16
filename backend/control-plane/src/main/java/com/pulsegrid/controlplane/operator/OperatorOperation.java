package com.pulsegrid.controlplane.operator;

import java.time.Instant;
import java.util.UUID;

public record OperatorOperation(UUID id, String operationType, String targetType, UUID targetId,
        UUID requesterId, String state, Instant requestedAt, Instant startedAt, Instant finishedAt,
        String safeResult) {}
