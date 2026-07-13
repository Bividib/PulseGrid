package com.pulsegrid.controlplane.support;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class PulseGridScriptConfigurationTest {

    @Test
    void localStartScriptUsesOneArtifactRootForControlPlaneAndWorkers() throws IOException {
        String script = Files.readString(findRepositoryRoot().resolve("pulsegrid.ps1"));

        assertThat(script).contains("$artifactRoot = Join-Path $RuntimeDir \"artifacts\"");

        int controlPlaneArtifactRoot = script.indexOf("`$env:PULSEGRID_ARTIFACTS_ROOT = '$($artifactRoot");
        int controlPlaneLaunch = script.indexOf("java -jar '$controlPlaneJar'");
        int workerArtifactRoot = script.indexOf("`$env:PULSEGRID_WORKER_ARTIFACT_ROOT = '$($artifactRoot");
        int workerLaunch = script.indexOf("java -jar '$workerJar'");

        assertThat(controlPlaneArtifactRoot).isNotNegative();
        assertThat(controlPlaneLaunch).isGreaterThan(controlPlaneArtifactRoot);
        assertThat(workerArtifactRoot).isNotNegative();
        assertThat(workerLaunch).isGreaterThan(workerArtifactRoot);
    }

    private Path findRepositoryRoot() {
        Path current = Path.of("").toAbsolutePath();
        while (current != null) {
            if (Files.exists(current.resolve("pulsegrid.ps1"))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException("Could not locate repository root from " + Path.of("").toAbsolutePath());
    }
}
