package com.pulsegrid.common.events;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AttemptStartedEventTest {
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    @Test
    void deserializesVersionOnePayloadWithoutArtifactPaths() throws Exception {
        AttemptStartedEvent event = mapper.readValue("""
                {
                  "jobId": "10000000-0000-0000-0000-000000000001",
                  "attemptId": "20000000-0000-0000-0000-000000000001",
                  "attemptNumber": 1,
                  "workerId": "30000000-0000-0000-0000-000000000001",
                  "workerName": "worker-am-a",
                  "region": "am",
                  "assignmentGeneration": 1,
                  "fencingToken": "fence-1",
                  "executionId": "container-1",
                  "startedAt": "2026-08-19T12:00:00Z"
                }
                """, AttemptStartedEvent.class);

        assertThat(event.executionId()).isEqualTo("container-1");
        assertThat(event.stdoutPath()).isNull();
        assertThat(event.stderrPath()).isNull();
        assertThat(event.artifactDir()).isNull();
    }
}
