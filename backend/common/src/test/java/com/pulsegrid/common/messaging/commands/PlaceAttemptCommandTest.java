package com.pulsegrid.common.messaging.commands;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PlaceAttemptCommandTest {
    @Test
    void defensivelyCopiesMaps() {
        Map<String, String> environment = new java.util.HashMap<>();
        environment.put("MODE", "test");

        PlaceAttemptCommand command = command(environment);
        environment.put("MODE", "changed");

        assertThat(command.environment()).containsEntry("MODE", "test");
    }

    @Test
    void rejectsInvalidResourceRequests() {
        assertThatThrownBy(() -> new PlaceAttemptCommand(
                UUID.randomUUID(),
                UUID.randomUUID(),
                1,
                UUID.randomUUID(),
                "eu",
                "python:3.11",
                "python main.py",
                Map.of(),
                0,
                512,
                null,
                60,
                Map.of()
        )).isInstanceOf(IllegalArgumentException.class);
    }

    private PlaceAttemptCommand command(Map<String, String> environment) {
        return new PlaceAttemptCommand(
                UUID.randomUUID(),
                UUID.randomUUID(),
                1,
                UUID.randomUUID(),
                "eu",
                "python:3.11",
                "python main.py",
                environment,
                1,
                512,
                null,
                60,
                Map.of("project", "demo")
        );
    }
}
