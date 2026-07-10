package com.pulsegrid.worker.artifacts;

import java.nio.file.Path;

public record AttemptArtifactPaths(
        Path attemptDirectory,
        Path stdoutPath,
        Path stderrPath,
        Path metadataPath,
        Path outputDirectory
) {
    public String attemptDirectoryString() {
        return attemptDirectory.toString();
    }

    public String stdoutPathString() {
        return stdoutPath.toString();
    }

    public String stderrPathString() {
        return stderrPath.toString();
    }
}
