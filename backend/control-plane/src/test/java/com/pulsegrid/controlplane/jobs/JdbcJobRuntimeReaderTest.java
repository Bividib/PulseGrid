package com.pulsegrid.controlplane.jobs;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulsegrid.controlplane.persistence.JsonbMapper;
import com.pulsegrid.controlplane.persistence.SqlLoader;
import com.pulsegrid.controlplane.projection.PublicPayloadSanitizer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.io.IOException;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class JdbcJobRuntimeReaderTest {
    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID JOB_ID = UUID.randomUUID();
    private static final UUID ATTEMPT_ID = UUID.randomUUID();

    @TempDir
    Path artifactRoot;

    @Test
    void rejectsStoredTraversalBeforeCheckingFileExistence() {
        JdbcJobRuntimeReader reader = reader(artifactRoot.getParent().resolve("outside.log").toString());

        assertThatThrownBy(() -> reader.tailLog(USER_ID, JOB_ID, ATTEMPT_ID, "stdout", 10))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("outside configured artifact root");
    }

    @Test
    void returnsExplicitUnavailableForMissingContainedArtifact() {
        JdbcJobRuntimeReader reader = reader(artifactRoot.resolve("missing.log").toString());

        JobLogTail tail = reader.tailLog(USER_ID, JOB_ID, ATTEMPT_ID, "stdout", 10);

        assertThat(tail.available()).isFalse();
        assertThat(tail.lines()).isEmpty();
    }

    @Test
    void boundsLineCountAndIndividualLineLength() throws Exception {
        Path log = artifactRoot.resolve("stdout.log");
        String longLine = "x".repeat(5000);
        Files.writeString(log, "first\nsecond\n" + longLine + "\n");
        JdbcJobRuntimeReader reader = reader(log.toString());

        JobLogTail tail = reader.tailLog(USER_ID, JOB_ID, ATTEMPT_ID, "stdout", 2);

        assertThat(tail.available()).isTrue();
        assertThat(tail.lines()).hasSize(2);
        assertThat(tail.lines().get(1)).hasSize(4096);
    }

    @Test
    void readsOnlyTheFinalOneMiBWindow() throws Exception {
        Path log = artifactRoot.resolve("large.log");
        Files.writeString(log, "must-not-be-read\n" + "x".repeat(1024 * 1024 + 128) + "\ntail-marker\n");
        JdbcJobRuntimeReader reader = reader(log.toString());

        JobLogTail tail = reader.tailLog(USER_ID, JOB_ID, ATTEMPT_ID, "stdout", 10);

        assertThat(tail.lines()).containsExactly("tail-marker");
        assertThat(tail.lines()).noneMatch(line -> line.contains("must-not-be-read"));
    }

    @Test
    void rejectsSymlinkEscapeWhenSupportedByThePlatform() throws Exception {
        Path outside = Files.createTempFile(artifactRoot.getParent(), "pulsegrid-outside-", ".log");
        Path link = artifactRoot.resolve("escaped.log");
        try {
            Files.createSymbolicLink(link, outside);
        } catch (UnsupportedOperationException | IOException | SecurityException exception) {
            org.junit.jupiter.api.Assumptions.assumeTrue(false,
                    "Symbolic links are unavailable in this test environment: " + exception.getClass().getSimpleName());
        }

        JdbcJobRuntimeReader reader = reader(link.toString());

        assertThatThrownBy(() -> reader.tailLog(USER_ID, JOB_ID, ATTEMPT_ID, "stdout", 10))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("outside configured artifact root");
    }

    @Test
    void downloadRejectsStoredTraversal() {
        JdbcJobRuntimeReader reader = reader(artifactRoot.getParent().resolve("outside.log").toString());

        assertThatThrownBy(() -> reader.downloadLog(USER_ID, JOB_ID, ATTEMPT_ID, "stdout"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("outside configured artifact root");
    }

    @Test
    void downloadIsBoundedToTenMiBAndReportsTruncation() throws Exception {
        Path log = artifactRoot.resolve("large-download.log");
        try (var channel = java.nio.channels.FileChannel.open(log,
                java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.WRITE)) {
            channel.position(10L * 1024 * 1024 + 127);
            channel.write(java.nio.ByteBuffer.wrap(new byte[] { 1 }));
        }
        JdbcJobRuntimeReader reader = reader(log.toString());

        JobLogDownload download = reader.downloadLog(USER_ID, JOB_ID, ATTEMPT_ID, "stderr");

        assertThat(download.bytes()).isEqualTo(10L * 1024 * 1024);
        assertThat(download.truncated()).isTrue();
        assertThat(download.path()).isEqualTo(log.toAbsolutePath().normalize());
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private JdbcJobRuntimeReader reader(String storedPath) {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        SqlLoader sqlLoader = mock(SqlLoader.class);
        when(sqlLoader.load(anyString())).thenReturn("select log_path");
        doReturn(List.of(storedPath)).when(jdbc).query(
                anyString(), any(SqlParameterSource.class), any(RowMapper.class));
        return new JdbcJobRuntimeReader(
                jdbc,
                new JsonbMapper(new ObjectMapper()),
                sqlLoader,
                artifactRoot.toString(),
                new PublicPayloadSanitizer());
    }
}
