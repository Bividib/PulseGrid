package com.pulsegrid.controlplane.messaging;

import com.pulsegrid.common.events.EventEnvelope;
import com.pulsegrid.common.messaging.MessageTypes;
import com.pulsegrid.common.messaging.commands.RunAttemptCommand;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MessageContractTest {
    @Test
    void envelopeRejectsBlankMetadata() {
        assertThatThrownBy(() -> new EventEnvelope<>(
                UUID.randomUUID(),
                " ",
                "v1",
                UUID.randomUUID(),
                Instant.now(),
                Map.of()
        )).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void envelopeRejectsUnexpectedTypeBeforeDomainDispatch() {
        EventEnvelope<Map<String, String>> envelope = EventEnvelope.of(
                MessageTypes.JOB_QUEUED,
                UUID.randomUUID(),
                Map.of("jobId", UUID.randomUUID().toString())
        );

        assertThatThrownBy(() -> envelope.requireType(MessageTypes.RUN_ATTEMPT))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Expected message type");
    }

    @Test
    void runCommandRejectsInvalidResourceRequest() {
        assertThatThrownBy(() -> new RunAttemptCommand(
                UUID.randomUUID(),
                UUID.randomUUID(),
                1,
                UUID.randomUUID(),
                "worker-eu-a",
                "eu",
                1,
                "token-1",
                "python:3.11",
                "python task.py",
                Map.of(),
                0,
                1024,
                null,
                60
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("CPU");
    }
}
