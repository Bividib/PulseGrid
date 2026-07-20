package com.pulsegrid.controlplane.jobs;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulsegrid.common.events.EventEnvelope;
import com.pulsegrid.common.events.JobQueuedEvent;
import com.pulsegrid.common.messaging.MessageTypes;
import com.pulsegrid.controlplane.admission.JobAdmissionController;
import com.pulsegrid.controlplane.admission.AdmissionViolation;
import com.pulsegrid.controlplane.admission.InvalidJobSubmissionException;
import com.pulsegrid.controlplane.api.JobSubmissionRequest;
import com.pulsegrid.controlplane.persistence.JsonbMapper;
import com.pulsegrid.controlplane.persistence.SqlLoader;
import com.pulsegrid.controlplane.projection.PublicPayloadSanitizer;
import com.pulsegrid.controlplane.support.JobSubmissionRequests;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.postgresql.util.PGobject;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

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

    private final NamedParameterJdbcTemplate jdbcTemplate = mock(NamedParameterJdbcTemplate.class);
    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
    private final JsonbMapper jsonbMapper = new JsonbMapper(objectMapper);
    private final SqlLoader sqlLoader = new SqlLoader(new DefaultResourceLoader());
    private final JobAdmissionController admissionController = new JobAdmissionController(List.of());
    private final JobSubmissionService service = new JobSubmissionService(
            jdbcTemplate,
            jsonbMapper,
            sqlLoader,
            admissionController,
            Clock.fixed(NOW, ZoneOffset.UTC),
            new PublicPayloadSanitizer()
    );

    @Test
    void immediateSubmissionIsQueuedAndCreatesOutboxRow() {
        JobSubmissionResult result = service.submit(UUID.fromString("00000000-0000-0000-0000-000000000001"), JobSubmissionRequests.valid());

        assertThat(result.status()).isEqualTo("QUEUED");
        ArgumentCaptor<SqlParameterSource> arguments = ArgumentCaptor.forClass(SqlParameterSource.class);
        verify(jdbcTemplate, times(4)).update(anyString(), arguments.capture());

        MapSqlParameterSource eventArguments = (MapSqlParameterSource) arguments.getAllValues().get(2);
        MapSqlParameterSource outboxArguments = (MapSqlParameterSource) arguments.getAllValues().get(3);
        assertThat(eventArguments.getValue("eventId")).isEqualTo(outboxArguments.getValue("eventId"));
        assertThat(eventArguments.getValue("eventType")).isEqualTo(MessageTypes.JOB_QUEUED);
        assertThat(((PGobject) eventArguments.getValue("payload")).getValue()).contains(result.submissionId().toString());
        PGobject payload = (PGobject) outboxArguments.getValue("payload");
        EventEnvelope<JobQueuedEvent> envelope = readJobQueuedEnvelope(payload.getValue());
        assertThat(envelope.eventId()).isEqualTo(outboxArguments.getValue("eventId"));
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

        JobSubmissionResult result = service.submit(UUID.fromString("00000000-0000-0000-0000-000000000001"), request);

        assertThat(result.status()).isEqualTo("CREATED");
        verify(jdbcTemplate, times(2)).update(anyString(), any(SqlParameterSource.class));
    }

    @Test
    void rejectedAdmissionPerformsNoDatabaseWrites() {
        JobAdmissionController rejectingController = new JobAdmissionController(List.of(request -> List.of(
                new AdmissionViolation("preferredRegion", "UNKNOWN_REGION", "Unknown cluster region.")
        )));
        JobSubmissionService rejectingService = new JobSubmissionService(
                jdbcTemplate,
                jsonbMapper,
                sqlLoader,
                rejectingController,
                Clock.fixed(NOW, ZoneOffset.UTC),
                new PublicPayloadSanitizer()
        );

        assertThatThrownBy(() -> rejectingService.submit(UUID.fromString("00000000-0000-0000-0000-000000000001"), JobSubmissionRequests.valid()))
                .isInstanceOf(InvalidJobSubmissionException.class);

        verify(jdbcTemplate, never()).update(anyString(), any(SqlParameterSource.class));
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
