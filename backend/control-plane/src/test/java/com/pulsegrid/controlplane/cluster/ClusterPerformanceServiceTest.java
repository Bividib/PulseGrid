package com.pulsegrid.controlplane.cluster;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ClusterPerformanceServiceTest {
    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void throughputIsCreditedOnlyToClusterHostingCurrentCompletingAttempt() throws Exception {
        UUID earlierCluster = UUID.randomUUID();
        UUID completingCluster = UUID.randomUUID();
        UUID jobId = UUID.randomUUID();
        UUID earlierAttempt = UUID.randomUUID();
        UUID currentAttempt = UUID.randomUUID();
        Instant finishedAt = Instant.parse("2026-08-19T12:30:00Z");
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);

        when(jdbc.query(anyString(), any(SqlParameterSource.class), any(RowMapper.class)))
                .thenAnswer(invocation -> {
                    MapSqlParameterSource parameters = invocation.getArgument(1);
                    RowMapper mapper = invocation.getArgument(2);
                    UUID requestedCluster = (UUID) parameters.getValue("clusterId");
                    UUID attemptId = requestedCluster.equals(completingCluster) ? currentAttempt : earlierAttempt;
                    ResultSet resultSet = mock(ResultSet.class);
                    when(resultSet.getObject("job_id", UUID.class)).thenReturn(jobId);
                    when(resultSet.getObject("current_attempt_id", UUID.class)).thenReturn(currentAttempt);
                    when(resultSet.getTimestamp("queued_at")).thenReturn(Timestamp.from(finishedAt.minus(2, ChronoUnit.MINUTES)));
                    when(resultSet.getTimestamp("routed_at")).thenReturn(Timestamp.from(finishedAt.minus(90, ChronoUnit.SECONDS)));
                    when(resultSet.getTimestamp("job_started")).thenReturn(Timestamp.from(finishedAt.minus(60, ChronoUnit.SECONDS)));
                    when(resultSet.getTimestamp("job_finished")).thenReturn(Timestamp.from(finishedAt));
                    when(resultSet.getObject("attempt_id", UUID.class)).thenReturn(attemptId);
                    when(resultSet.getInt("attempt_number")).thenReturn(requestedCluster.equals(completingCluster) ? 2 : 1);
                    when(resultSet.getTimestamp("attempt_created")).thenReturn(Timestamp.from(finishedAt.minus(90, ChronoUnit.SECONDS)));
                    when(resultSet.getTimestamp("attempt_started")).thenReturn(Timestamp.from(finishedAt.minus(60, ChronoUnit.SECONDS)));
                    when(resultSet.getTimestamp("attempt_finished")).thenReturn(Timestamp.from(finishedAt));
                    return List.of(mapper.mapRow(resultSet, 0));
                });

        ClusterPerformanceService service = new ClusterPerformanceService(jdbc);
        Instant from = finishedAt.minus(1, ChronoUnit.HOURS);
        Instant to = finishedAt.plus(1, ChronoUnit.MINUTES);

        assertThat(service.performance(earlierCluster, from, to, "throughput")
                .summary().throughputJobsPerMinute()).isZero();
        assertThat(service.performance(completingCluster, from, to, "throughput")
                .summary().throughputJobsPerMinute()).isGreaterThan(0);
    }
}
