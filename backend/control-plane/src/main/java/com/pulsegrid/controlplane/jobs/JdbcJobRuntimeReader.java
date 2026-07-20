package com.pulsegrid.controlplane.jobs;

import com.pulsegrid.controlplane.persistence.JsonbMapper;
import com.pulsegrid.controlplane.persistence.SqlLoader;
import com.pulsegrid.controlplane.api.BadRequestException;
import com.pulsegrid.controlplane.projection.PublicPayloadSanitizer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.channels.Channels;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.file.StandardOpenOption;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

@Repository
public class JdbcJobRuntimeReader implements JobRuntimeReader {
    private static final int DEFAULT_LOG_LINES = 80;
    private static final int MAX_LOG_LINES = 500;
    private static final int MAX_LOG_LINE_LENGTH = 4096;
    private static final long MAX_LOG_READ_BYTES = 1024L * 1024L;
    private static final long MAX_LOG_DOWNLOAD_BYTES = 10L * 1024L * 1024L;

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final JsonbMapper jsonbMapper;
    private final SqlLoader sqlLoader;
    private final Path artifactRoot;
    private final PublicPayloadSanitizer payloadSanitizer;

    public JdbcJobRuntimeReader(
            NamedParameterJdbcTemplate jdbcTemplate,
            JsonbMapper jsonbMapper,
            SqlLoader sqlLoader,
            @Value("${pulsegrid.artifacts.root:./data/artifacts}") String artifactRoot,
            PublicPayloadSanitizer payloadSanitizer
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.jsonbMapper = jsonbMapper;
        this.sqlLoader = sqlLoader;
        this.artifactRoot = Path.of(artifactRoot).toAbsolutePath().normalize();
        this.payloadSanitizer = payloadSanitizer;
    }

    @Override
    public List<JobAttemptView> listAttempts(UUID userId, UUID jobId) {
        return jdbcTemplate.query(
                sqlLoader.load("jobs/list-attempts.sql"),
                new MapSqlParameterSource().addValue("jobId", jobId).addValue("userId", userId),
                (resultSet, rowNumber) -> attempt(resultSet)
        );
    }

    @Override
    public List<JobEventView> listEvents(UUID userId, UUID jobId) {
        return jdbcTemplate.query(
                sqlLoader.load("jobs/list-events.sql"),
                new MapSqlParameterSource().addValue("jobId", jobId).addValue("userId", userId),
                (resultSet, rowNumber) -> event(resultSet)
        );
    }

    @Override
    public JobLogTail tailLog(UUID userId, UUID jobId, UUID attemptId, String stream, int maxLines) {
        String normalizedStream = normalizeStream(stream);
        int boundedMaxLines = boundMaxLines(maxLines);
        Path path = loadLogPath(userId, jobId, attemptId, normalizedStream);
        if (path == null) {
            return new JobLogTail(jobId, attemptId, normalizedStream, false, boundedMaxLines, List.of());
        }
        ensureInsideArtifactRoot(path);
        if (Files.notExists(path)) {
            return new JobLogTail(jobId, attemptId, normalizedStream, false, boundedMaxLines, List.of());
        }
        ensureRealPathInsideArtifactRoot(path);
        return new JobLogTail(jobId, attemptId, normalizedStream, true, boundedMaxLines, tail(path, boundedMaxLines));
    }

    @Override
    public JobLogDownload downloadLog(UUID userId, UUID jobId, UUID attemptId, String stream) {
        String normalizedStream=normalizeStream(stream); Path path=loadLogPath(userId,jobId,attemptId,normalizedStream);
        if(path==null)throw new NoSuchElementException("Attempt log is unavailable.");
        ensureInsideArtifactRoot(path);
        if(Files.notExists(path))throw new NoSuchElementException("Attempt log is unavailable.");
        ensureRealPathInsideArtifactRoot(path);
        try { long size=Files.size(path); return new JobLogDownload(jobId,attemptId,normalizedStream,path,Math.min(size,MAX_LOG_DOWNLOAD_BYTES),size>MAX_LOG_DOWNLOAD_BYTES); }
        catch(IOException exception){throw new UncheckedIOException("Attempt log could not be inspected.",exception);}
    }

    private JobAttemptView attempt(ResultSet resultSet) throws SQLException {
        return new JobAttemptView(
                resultSet.getObject("attempt_id", UUID.class),
                resultSet.getObject("job_id", UUID.class),
                resultSet.getInt("attempt_number"),
                resultSet.getString("status"),
                resultSet.getObject("cluster_id", UUID.class),
                resultSet.getString("cluster_name"),
                resultSet.getString("region"),
                resultSet.getObject("worker_id", UUID.class),
                resultSet.getString("worker_name"),
                instant(resultSet.getTimestamp("started_at")),
                instant(resultSet.getTimestamp("finished_at")),
                resultSet.getObject("exit_code", Integer.class),
                payloadSanitizer.failureSummary(
                        resultSet.getString("status"),
                        resultSet.getObject("exit_code", Integer.class)),
                resultSet.getString("stdout_path") != null,
                resultSet.getString("stderr_path") != null,
                resultSet.getString("artifact_dir") != null
        );
    }

    private JobEventView event(ResultSet resultSet) throws SQLException {
        return new JobEventView(
                resultSet.getObject("event_id", UUID.class),
                resultSet.getObject("job_id", UUID.class),
                resultSet.getObject("attempt_id", UUID.class),
                resultSet.getString("event_type"),
                payloadSanitizer.sanitize(jsonbMapper.readMap(resultSet.getString("payload"))),
                instant(resultSet.getTimestamp("created_at"))
        );
    }

    private Path loadLogPath(UUID userId, UUID jobId, UUID attemptId, String stream) {
        List<String> paths = jdbcTemplate.query(
                sqlLoader.load("jobs/get-attempt-log-path.sql"),
                new MapSqlParameterSource()
                        .addValue("jobId", jobId)
                        .addValue("userId", userId)
                        .addValue("attemptId", attemptId)
                        .addValue("stream", stream),
                (resultSet, rowNumber) -> resultSet.getString("log_path")
        );
        if (paths.isEmpty()) {
            throw new NoSuchElementException("Attempt " + attemptId + " was not found for job " + jobId + ".");
        }
        String path = paths.get(0);
        return path == null || path.isBlank() ? null : Path.of(path).toAbsolutePath().normalize();
    }

    private List<String> tail(Path path, int maxLines) {
        ArrayDeque<String> lines = new ArrayDeque<>(maxLines);
        try (SeekableByteChannel channel = Files.newByteChannel(path, StandardOpenOption.READ)) {
            long start = Math.max(0, channel.size() - MAX_LOG_READ_BYTES);
            channel.position(start);
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    Channels.newInputStream(channel), StandardCharsets.UTF_8))) {
                if (start > 0) reader.readLine();
                reader.lines().forEach(line -> {
                if (lines.size() == maxLines) {
                    lines.removeFirst();
                }
                    lines.addLast(line.substring(0, Math.min(line.length(), MAX_LOG_LINE_LENGTH)));
                });
            }
            return new ArrayList<>(lines);
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed to read attempt log.", ex);
        }
    }

    private void ensureInsideArtifactRoot(Path path) {
        if (!path.startsWith(artifactRoot)) {
            throw new IllegalStateException("Stored artifact path is outside configured artifact root.");
        }
    }

    private void ensureRealPathInsideArtifactRoot(Path path) {
        try {
            if (!path.toRealPath().startsWith(artifactRoot.toRealPath())) {
                throw new IllegalStateException("Stored artifact path is outside configured artifact root.");
            }
        } catch (IOException exception) {
            throw new UncheckedIOException("Attempt log could not be resolved safely.", exception);
        }
    }

    private String normalizeStream(String stream) {
        if ("stdout".equals(stream) || "stderr".equals(stream)) {
            return stream;
        }
        throw new BadRequestException("Log stream must be stdout or stderr.");
    }

    private int boundMaxLines(int maxLines) {
        if (maxLines < 1) {
            return DEFAULT_LOG_LINES;
        }
        return Math.min(maxLines, MAX_LOG_LINES);
    }

    private Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }

}
