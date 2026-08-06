package com.pulsegrid.controlplane.observability;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.jms.ConnectionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;

@ExtendWith(MockitoExtension.class)
class BrokerManagementServiceTest {
    @Mock private JdbcTemplate jdbc;
    @Mock private ObjectProvider<ConnectionFactory> connections;
    private ObjectMapper mapper;
    private BrokerManagementService service;

    @BeforeEach
    void setUp() {
        mapper = new ObjectMapper();
        service = new BrokerManagementService(mapper, jdbc, connections,
                "http://localhost:8081/SEMP/v2/config", "pulsegrid", "admin", "admin",
                "http://localhost:8081");
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void restartRetryIsBlockedWhenTheOperationCannotBeCorrelated() throws Exception {
        doReturn(List.of()).when(jdbc).query(anyString(), any(org.springframework.jdbc.core.RowMapper.class), any(Object[].class));
        var payload = mapper.readTree("""
                {"eventType":"command.worker.restart","payload":{
                  "operationId":"136b44e3-2841-4303-bdab-483776e6c674",
                  "workerId":"20000000-0000-0000-0000-000000000005"}}
                """);

        var assessment = service.assessRetry("command.worker.restart", payload);

        assertThat(assessment.allowed()).isFalse();
        assertThat(assessment.reason()).isEqualTo("No matching restart operation exists in PostgreSQL.");
    }

    @Test
    void runAttemptRetryIsBlockedWithoutFencedAssignmentData() throws Exception {
        var payload = mapper.readTree("""
                {"eventType":"command.worker.run-attempt","payload":{}}
                """);

        var assessment = service.assessRetry("command.worker.run-attempt", payload);

        assertThat(assessment.allowed()).isFalse();
        assertThat(assessment.reason()).contains("missing assignment data");
    }

    @Test
    void unknownCommandsAreNeverRetriedGenerically() throws Exception {
        var assessment = service.assessRetry("command.worker.future-operation", mapper.readTree("{}"));

        assertThat(assessment.allowed()).isFalse();
        assertThat(assessment.reason()).contains("does not have a safe retry policy");
    }
}
