package com.pulsegrid.controlplane.jobs;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulsegrid.controlplane.admission.JobAdmissionController;
import com.pulsegrid.controlplane.api.JobSubmissionRequest;
import com.pulsegrid.controlplane.support.JobSubmissionRequests;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class JobSubmissionServiceTest {
    private static final Instant NOW = Instant.parse("2026-06-19T12:00:00Z");

    private final JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
    private final JobAdmissionController admissionController = new JobAdmissionController(List.of());
    private final JobSubmissionService service = new JobSubmissionService(
            jdbcTemplate,
            new ObjectMapper(),
            admissionController,
            Clock.fixed(NOW, ZoneOffset.UTC)
    );

    @Test
    void immediateSubmissionIsQueuedAndCreatesOutboxRow() {
        JobSubmissionResult result = service.submit(JobSubmissionRequests.valid());

        assertThat(result.status()).isEqualTo("QUEUED");
        verify(jdbcTemplate, times(3)).update(anyString(), any(Object[].class));
    }

    @Test
    void futureSubmissionIsCreatedWithoutOutboxRow() {
        JobSubmissionRequest request = JobSubmissionRequests.valid(NOW.plusSeconds(60));

        JobSubmissionResult result = service.submit(request);

        assertThat(result.status()).isEqualTo("CREATED");
        verify(jdbcTemplate, times(2)).update(anyString(), any(Object[].class));
    }
}
