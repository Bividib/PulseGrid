package com.pulsegrid.controlplane.cluster.regional;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulsegrid.common.domain.AttemptStatus;
import com.pulsegrid.common.domain.JobStatus;
import com.pulsegrid.common.messaging.commands.CancelClusterAttemptCommand;
import com.pulsegrid.controlplane.persistence.JsonbMapper;
import com.pulsegrid.controlplane.persistence.SqlLoader;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import java.sql.ResultSet;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JdbcRegionalCancellationRepositoryTest {
    private static final UUID JOB_ID = UUID.fromString("30000000-0000-0000-0000-000000000001");
    private static final UUID ATTEMPT_ID = UUID.fromString("40000000-0000-0000-0000-000000000001");
    private static final UUID WORKER_ID = UUID.fromString("20000000-0000-0000-0000-000000000001");
    private static final Instant NOW = Instant.parse("2026-06-20T12:00:00Z");

    private final NamedParameterJdbcTemplate jdbcTemplate = mock(NamedParameterJdbcTemplate.class);
    private final JdbcRegionalCancellationRepository repository = new JdbcRegionalCancellationRepository(
            jdbcTemplate,
            new JsonbMapper(new ObjectMapper().findAndRegisterModules()),
            new SqlLoader(new DefaultResourceLoader()),
            Clock.fixed(NOW, ZoneOffset.UTC)
    );

    @Test
    void matchingCancellationDispatchesWorkerCommandToOutbox() throws Exception {
        stubState(JobStatus.CANCEL_REQUESTED, AttemptStatus.RUNNING, "fence-1", 1);
        when(jdbcTemplate.update(anyString(), any(SqlParameterSource.class))).thenReturn(1);

        RegionalCancellationResult result = repository.dispatch(command("fence-1", 1));

        assertThat(result.status()).isEqualTo(RegionalCancellationStatus.DISPATCHED);
        assertThat(result.workerId()).isEqualTo(WORKER_ID);
        ArgumentCaptor<SqlParameterSource> params = ArgumentCaptor.forClass(SqlParameterSource.class);
        verify(jdbcTemplate).update(contains("INSERT INTO outbox_events"), params.capture());
        assertThat(((MapSqlParameterSource) params.getValue()).getValue("eventType"))
                .isEqualTo("command.worker.cancel-attempt");
        assertThat(((MapSqlParameterSource) params.getValue()).getValue("topic"))
                .isEqualTo("pulsegrid/command/worker/eu/worker-eu-a/cancel-attempt/v1");
    }

    @Test
    void staleCancellationDoesNotWriteOutbox() throws Exception {
        stubState(JobStatus.RUNNING, AttemptStatus.RUNNING, "new-fence", 2);

        RegionalCancellationResult result = repository.dispatch(command("old-fence", 1));

        assertThat(result.status()).isEqualTo(RegionalCancellationStatus.STALE);
        verify(jdbcTemplate, never()).update(anyString(), any(SqlParameterSource.class));
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private void stubState(
            JobStatus jobStatus,
            AttemptStatus attemptStatus,
            String fencingToken,
            int generation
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
                    when(resultSet.getString("region")).thenReturn("eu");
                    when(resultSet.getObject("worker_id", UUID.class)).thenReturn(WORKER_ID);
                    when(resultSet.getString("worker_name")).thenReturn("worker-eu-a");
                    when(resultSet.getInt("assignment_generation")).thenReturn(generation);
                    when(resultSet.getString("fencing_token")).thenReturn(fencingToken);
                    return List.of(mapper.mapRow(resultSet, 0));
                });
    }

    private CancelClusterAttemptCommand command(String fencingToken, int generation) {
        return new CancelClusterAttemptCommand(
                JOB_ID,
                ATTEMPT_ID,
                1,
                "eu",
                generation,
                fencingToken,
                "user requested cancellation",
                NOW
        );
    }
}
