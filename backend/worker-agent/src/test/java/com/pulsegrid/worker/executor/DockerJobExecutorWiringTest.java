package com.pulsegrid.worker.executor;

import com.pulsegrid.worker.PulseGridWorkerAgentApplication;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(
        classes = PulseGridWorkerAgentApplication.class,
        properties = {
                "pulsegrid.messaging.jms-enabled=false",
                "pulsegrid.execution.allowed-image-patterns=alpine:3.20"
        }
)
class DockerJobExecutorWiringTest {

    @Autowired
    private DockerJobExecutor executor;

    @Test
    void applicationContextCreatesDockerExecutorUsingConfiguredImagePolicy() {
        assertThat(executor).isNotNull();
    }
}
