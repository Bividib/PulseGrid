package com.pulsegrid.controlplane.cluster.regional;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulsegrid.common.domain.AttemptStatus;
import com.pulsegrid.common.domain.JobStatus;
import com.pulsegrid.common.events.AttemptCompletedEvent;
import com.pulsegrid.common.events.AttemptFailedEvent;
import com.pulsegrid.common.events.AttemptStartedEvent;
import com.pulsegrid.controlplane.persistence.JsonbMapper;
import com.pulsegrid.controlplane.persistence.SqlLoader;
import com.pulsegrid.controlplane.observability.PulseGridTransitionMetrics;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import java.sql.ResultSet;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JdbcAttemptLifecycleRepositoryTest {
    private static final UUID JOB_ID = UUID.fromString("30000000-0000-0000-0000-000000000001");
    private static final UUID ATTEMPT_ID = UUID.fromString("40000000-0000-0000-0000-000000000001");
    private static final UUID WORKER_ID = UUID.fromString("20000000-0000-0000-0000-000000000001");
    private static final Instant NOW = Instant.parse("2026-06-20T12:00:00Z");

    private final NamedParameterJdbcTemplate jdbcTemplate = mock(NamedParameterJdbcTemplate.class);
    private final PulseGridTransitionMetrics metrics = mock(PulseGridTransitionMetrics.class);
    private final JdbcAttemptLifecycleRepository repository = new JdbcAttemptLifecycleRepository(
            jdbcTemplate,
            new JsonbMapper(new ObjectMapper().findAndRegisterModules()),
            new SqlLoader(new DefaultResourceLoader()),
            nextRetryCount -> Duration.ofSeconds(10),
            metrics
    );

    @Test
    void startedEventMovesAssignedAttemptAndScheduledJobToRunning() throws Exception {
        stubState(JobStatus.SCHEDULED, AttemptStatus.ASSIGNED, WORKER_ID, 1, "fence-1");
        when(jdbcTemplate.update(anyString(), any(SqlParameterSource.class))).thenReturn(1);

        AttemptLifecycleResult result = repository.recordStarted(startedEvent("fence-1"));

        assertThat(result.status()).isEqualTo(AttemptLifecycleStatus.RECORDED);
        ArgumentCaptor<SqlParameterSource> updates = ArgumentCaptor.forClass(SqlParameterSource.class);
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate, times(3)).update(sql.capture(), updates.capture());
        assertThat(sql.getAllValues().get(0)).contains(
                "lease_expires_at = CAST(:startedAt AS timestamptz) + (s.timeout_seconds * INTERVAL '1 second')");
        MapSqlParameterSource attemptUpdate = (MapSqlParameterSource) updates.getAllValues().get(0);
        assertThat(attemptUpdate.getValue("status")).isEqualTo("RUNNING");
        assertThat(attemptUpdate.getValue("stdoutPath")).isEqualTo("stdout.log");
        assertThat(attemptUpdate.getValue("stderrPath")).isEqualTo("stderr.log");
        assertThat(attemptUpdate.getValue("artifactDir")).isEqualTo("artifact-dir");
        assertThat(((MapSqlParameterSource) updates.getAllValues().get(1)).getValue("status")).isEqualTo("RUNNING");
    }

    @Test
    void staleFencingTokenIsIgnoredWithoutDatabaseUpdates() throws Exception {
        stubState(JobStatus.SCHEDULED, AttemptStatus.ASSIGNED, WORKER_ID, 1, "newer-fence");

        AttemptLifecycleResult result = repository.recordStarted(startedEvent("old-fence"));

        assertThat(result.status()).isEqualTo(AttemptLifecycleStatus.STALE);
        verify(jdbcTemplate, never()).update(anyString(), any(SqlParameterSource.class));
    }

    @Test
    void completedEventMarksAttemptAndJobTerminalAndReleasesAllocation() throws Exception {
        stubState(JobStatus.RUNNING, AttemptStatus.RUNNING, WORKER_ID, 1, "fence-1");
        when(jdbcTemplate.update(anyString(), any(SqlParameterSource.class))).thenReturn(1);

        AttemptLifecycleResult result = repository.recordCompleted(completedEvent());

        assertThat(result.status()).isEqualTo(AttemptLifecycleStatus.RECORDED);
        ArgumentCaptor<SqlParameterSource> updates = ArgumentCaptor.forClass(SqlParameterSource.class);
        verify(jdbcTemplate, times(4)).update(anyString(), updates.capture());
        assertThat(((MapSqlParameterSource) updates.getAllValues().get(0)).getValue("status")).isEqualTo("SUCCEEDED");
        assertThat(((MapSqlParameterSource) updates.getAllValues().get(1)).getValue("status")).isEqualTo("SUCCEEDED");
        assertThat(((MapSqlParameterSource) updates.getAllValues().get(2)).getValue("attemptId")).isEqualTo(ATTEMPT_ID);
    }

    @Test
    void completedEventAfterCancelRequestStillMarksJobTerminal() throws Exception {
        stubState(JobStatus.CANCEL_REQUESTED, AttemptStatus.RUNNING, WORKER_ID, 1, "fence-1");
        when(jdbcTemplate.update(anyString(), any(SqlParameterSource.class))).thenReturn(1);

        AttemptLifecycleResult result = repository.recordCompleted(completedEvent());

        assertThat(result.status()).isEqualTo(AttemptLifecycleStatus.RECORDED);
        ArgumentCaptor<SqlParameterSource> updates = ArgumentCaptor.forClass(SqlParameterSource.class);
        verify(jdbcTemplate, times(4)).update(anyString(), updates.capture());
        assertThat(((MapSqlParameterSource) updates.getAllValues().get(1)).getValue("status")).isEqualTo("SUCCEEDED");
    }

    @Test
    void lostAttemptAfterCancelRequestAppliesFailureOutcome() throws Exception {
        stubState(JobStatus.CANCEL_REQUESTED, AttemptStatus.RUNNING, WORKER_ID, 1, "fence-1", 0, 0);
        when(jdbcTemplate.update(anyString(), any(SqlParameterSource.class))).thenReturn(1);

        AttemptLifecycleResult result = repository.recordLost(ATTEMPT_ID, NOW, "Worker stopped responding.");

        assertThat(result.status()).isEqualTo(AttemptLifecycleStatus.RECORDED);
        ArgumentCaptor<SqlParameterSource> updates = ArgumentCaptor.forClass(SqlParameterSource.class);
        verify(jdbcTemplate, times(6)).update(anyString(), updates.capture());
        assertThat(((MapSqlParameterSource) updates.getAllValues().get(0)).getValue("status")).isEqualTo("LOST");
        assertThat(((MapSqlParameterSource) updates.getAllValues().get(3)).getValue("status")).isEqualTo("DEAD_LETTER");
    }

    @Test
    void failedEventWithRemainingRetriesMarksJobRetrying() throws Exception {
        stubState(JobStatus.RUNNING, AttemptStatus.RUNNING, WORKER_ID, 1, "fence-1", 0, 2);
        when(jdbcTemplate.update(anyString(), any(SqlParameterSource.class))).thenReturn(1);

        AttemptLifecycleResult result = repository.recordFailed(failedEvent("Container exited with status 2.", 2));

        assertThat(result.status()).isEqualTo(AttemptLifecycleStatus.RECORDED);
        assertThat(result.message()).contains("retry 1");
        ArgumentCaptor<SqlParameterSource> updates = ArgumentCaptor.forClass(SqlParameterSource.class);
        verify(jdbcTemplate, times(6)).update(anyString(), updates.capture());
        assertThat(((MapSqlParameterSource) updates.getAllValues().get(0)).getValue("status")).isEqualTo("FAILED");
        assertThat(((MapSqlParameterSource) updates.getAllValues().get(3)).getValue("status")).isEqualTo("RETRYING");
        assertThat(((MapSqlParameterSource) updates.getAllValues().get(3)).getValue("retryCount")).isEqualTo(1);
        assertThat(((MapSqlParameterSource) updates.getAllValues().get(4)).getValue("createdAt"))
                .isEqualTo(java.sql.Timestamp.from(NOW.plusSeconds(10).plusNanos(1_000)));
    }

    @Test
    void failedEventWithNoRetriesMovesJobToDeadLetter() throws Exception {
        stubState(JobStatus.RUNNING, AttemptStatus.RUNNING, WORKER_ID, 1, "fence-1", 0, 0);
        when(jdbcTemplate.update(anyString(), any(SqlParameterSource.class))).thenReturn(1);

        AttemptLifecycleResult result = repository.recordFailed(failedEvent("Container exited with status 2.", 2));

        assertThat(result.status()).isEqualTo(AttemptLifecycleStatus.RECORDED);
        assertThat(result.message()).contains("DEAD_LETTER");
        ArgumentCaptor<SqlParameterSource> updates = ArgumentCaptor.forClass(SqlParameterSource.class);
        verify(jdbcTemplate, times(6)).update(anyString(), updates.capture());
        assertThat(((MapSqlParameterSource) updates.getAllValues().get(0)).getValue("status")).isEqualTo("FAILED");
        assertThat(((MapSqlParameterSource) updates.getAllValues().get(3)).getValue("status")).isEqualTo("DEAD_LETTER");
        assertThat(((MapSqlParameterSource) updates.getAllValues().get(4)).getValue("createdAt"))
                .isEqualTo(java.sql.Timestamp.from(NOW.plusSeconds(10).plusNanos(1_000)));
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private void stubState(
            JobStatus jobStatus,
            AttemptStatus attemptStatus,
            UUID workerId,
            int generation,
            String fencingToken
    ) throws Exception {
        stubState(jobStatus, attemptStatus, workerId, generation, fencingToken, 0, 0);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private void stubState(
            JobStatus jobStatus,
            AttemptStatus attemptStatus,
            UUID workerId,
            int generation,
            String fencingToken,
            int retryCount,
            int maxRetries
    ) throws Exception {
        when(jdbcTemplate.query(contains("FROM job_attempts"), any(SqlParameterSource.class), any(RowMapper.class)))
                .thenAnswer(invocation -> {
                    RowMapper mapper = invocation.getArgument(2);
                    ResultSet resultSet = mock(ResultSet.class);
                    when(resultSet.getObject("job_id", UUID.class)).thenReturn(JOB_ID);
                    when(resultSet.getString("job_status")).thenReturn(jobStatus.name());
                    when(resultSet.getObject("current_attempt_id", UUID.class)).thenReturn(ATTEMPT_ID);
                    when(resultSet.getObject("attempt_id", UUID.class)).thenReturn(ATTEMPT_ID);
                    when(resultSet.getInt("attempt_number")).thenReturn(1);
                    when(resultSet.getString("attempt_status")).thenReturn(attemptStatus.name());
                    when(resultSet.getObject("worker_id", UUID.class)).thenReturn(workerId);
                    when(resultSet.getInt("assignment_generation")).thenReturn(generation);
                    when(resultSet.getString("fencing_token")).thenReturn(fencingToken);
                    when(resultSet.getInt("retry_count")).thenReturn(retryCount);
                    when(resultSet.getInt("max_retries")).thenReturn(maxRetries);
                    return List.of(mapper.mapRow(resultSet, 0));
                });
    }

    private AttemptStartedEvent startedEvent(String fencingToken) {
        return new AttemptStartedEvent(
                JOB_ID,
                ATTEMPT_ID,
                1,
                WORKER_ID,
                "worker-eu-a",
                "eu",
                1,
                fencingToken,
                "container-1",
                "stdout.log",
                "stderr.log",
                "artifact-dir",
                NOW
        );
    }

    private AttemptCompletedEvent completedEvent() {
        return new AttemptCompletedEvent(
                JOB_ID,
                ATTEMPT_ID,
                1,
                WORKER_ID,
                "worker-eu-a",
                "eu",
                1,
                "fence-1",
                0,
                "stdout.log",
                "stderr.log",
                "artifact-dir",
                NOW.plusSeconds(10)
        );
    }

    private AttemptFailedEvent failedEvent(String reason, Integer exitCode) {
        return new AttemptFailedEvent(
                JOB_ID,
                ATTEMPT_ID,
                1,
                WORKER_ID,
                "worker-eu-a",
                "eu",
                1,
                "fence-1",
                exitCode,
                reason,
                "stdout.log",
                "stderr.log",
                "artifact-dir",
                NOW.plusSeconds(10)
        );
    }
}
