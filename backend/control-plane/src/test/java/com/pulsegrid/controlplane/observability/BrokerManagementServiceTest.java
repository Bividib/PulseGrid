package com.pulsegrid.controlplane.observability;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.jms.ConnectionFactory;
import jakarta.jms.Connection;
import jakarta.jms.Message;
import jakarta.jms.MessageConsumer;
import jakarta.jms.Queue;
import jakarta.jms.Session;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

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

    @Test
    void permanentDeleteCommitsTheBrokerTransactionBeforeReportingSuccess() throws Exception {
        ConnectionFactory factory = mock(ConnectionFactory.class);
        Connection connection = mock(Connection.class);
        Session session = mock(Session.class);
        Queue queue = mock(Queue.class);
        MessageConsumer consumer = mock(MessageConsumer.class);
        Message message = mock(Message.class);
        doReturn(factory).when(connections).getIfAvailable();
        when(factory.createConnection()).thenReturn(connection);
        when(connection.createSession(true, Session.SESSION_TRANSACTED)).thenReturn(session);
        when(session.createQueue("q.pulsegrid.dlq")).thenReturn(queue);
        when(session.createConsumer(queue, "JMSMessageID = 'ID:message-1'")).thenReturn(consumer);
        when(consumer.receive(2_000)).thenReturn(message);
        when(message.getJMSCorrelationID()).thenReturn("correlation-1");

        var result = service.delete(UUID.randomUUID(), "q.pulsegrid.dlq", "ID:message-1");

        assertThat(result.status()).isEqualTo("SUCCEEDED");
        verify(session).commit();
        verify(message, never()).acknowledge();
    }
}
