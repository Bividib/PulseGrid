package com.pulsegrid.controlplane.jobs;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulsegrid.common.events.EventEnvelope;
import com.pulsegrid.common.events.JobQueuedEvent;
import com.pulsegrid.common.messaging.MessageTypes;
import com.pulsegrid.controlplane.admission.JobAdmissionController;
import com.pulsegrid.controlplane.admission.AdmissionViolation;
import com.pulsegrid.controlplane.admission.InvalidJobSubmissionException;
import com.pulsegrid.controlplane.api.JobSubmissionRequest;
import com.pulsegrid.controlplane.support.JobSubmissionRequests;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.postgresql.util.PGobject;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class JobSubmissionServiceTest {
    private static final Instant NOW = Instant.parse("2026-06-19T12:00:00Z");

    private final JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
    private final JobAdmissionController admissionController = new JobAdmissionController(List.of());
    private final JobSubmissionService service = new JobSubmissionService(
            jdbcTemplate,
            objectMapper,
            admissionController,
            Clock.fixed(NOW, ZoneOffset.UTC)
    );

    @Test
    void immediateSubmissionIsQueuedAndCreatesOutboxRow() {
        JobSubmissionResult result = service.submit(JobSubmissionRequests.valid());

        assertThat(result.status()).isEqualTo("QUEUED");
        ArgumentCaptor<Object[]> arguments = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate, times(3)).update(anyString(), arguments.capture());

        Object[] outboxArguments = arguments.getAllValues().get(2);
        PGobject payload = (PGobject) outboxArguments[3];
        EventEnvelope<JobQueuedEvent> envelope = readJobQueuedEnvelope(payload.getValue());
        assertThat(envelope.eventId()).isEqualTo(outboxArguments[0]);
        assertThat(envelope.eventType()).isEqualTo(MessageTypes.JOB_QUEUED);
        assertThat(envelope.version()).isEqualTo("v1");
        assertThat(envelope.correlationId()).isEqualTo(result.jobId());
        assertThat(envelope.occurredAt()).isEqualTo(NOW);
        assertThat(envelope.payload().jobId()).isEqualTo(result.jobId());
        assertThat(envelope.payload().submissionId()).isEqualTo(result.submissionId());
    }

    @Test
    void futureSubmissionIsCreatedWithoutOutboxRow() {
        JobSubmissionRequest request = JobSubmissionRequests.valid(NOW.plusSeconds(60));

        JobSubmissionResult result = service.submit(request);

        assertThat(result.status()).isEqualTo("CREATED");
        verify(jdbcTemplate, times(2)).update(anyString(), any(Object[].class));
    }

    @Test
    void rejectedAdmissionPerformsNoDatabaseWrites() {
        JobAdmissionController rejectingController = new JobAdmissionController(List.of(request -> List.of(
                new AdmissionViolation("preferredRegion", "UNKNOWN_REGION", "Unknown cluster region.")
        )));
        JobSubmissionService rejectingService = new JobSubmissionService(
                jdbcTemplate,
                objectMapper,
                rejectingController,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );

        assertThatThrownBy(() -> rejectingService.submit(JobSubmissionRequests.valid()))
                .isInstanceOf(InvalidJobSubmissionException.class);

        verify(jdbcTemplate, never()).update(anyString(), any(Object[].class));
    }

    private EventEnvelope<JobQueuedEvent> readJobQueuedEnvelope(String json) {
        try {
            var type = objectMapper.getTypeFactory()
                    .constructParametricType(EventEnvelope.class, JobQueuedEvent.class);
            return objectMapper.readValue(json, type);
        } catch (Exception ex) {
            throw new AssertionError("Failed to read job queued envelope", ex);
        }
    }
}
