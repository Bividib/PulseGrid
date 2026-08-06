package com.pulsegrid.controlplane.observability;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class BrokerStatusServiceTest {
    private HttpServer server;

    @AfterEach void stopServer() { if (server != null) server.stop(0); }

    @Test void reportsLiveBrokerDataAndExcludesDeliveryIncidentsFromQueueDepth() throws Exception {
        server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/SEMP/v2/monitor/msgVpns/pulsegrid/queues", exchange -> json(exchange, """
                {"data":[{"queueName":"q.pulsegrid.jobs"},{"queueName":"q.pulsegrid.dlq"}],
                 "collections":[{"msgs":{"count":3}},{"msgs":{"count":2}}]}
                """));
        server.createContext("/SEMP/v2/monitor/msgVpns/pulsegrid/clients", exchange -> json(exchange, """
                {"data":[
                  {"clientUsername":"pulsegrid-worker","uptime":100},
                  {"clientUsername":"pulsegrid-worker","uptime":100},
                  {"clientUsername":"pulsegrid-control-plane","uptime":100},
                  {"clientUsername":"pulsegrid-control-plane","uptime":100},
                  {"clientUsername":"pulsegrid-control-plane","uptime":100},
                  {"clientUsername":"pulsegrid-control-plane","uptime":100},
                  {"clientUsername":"pulsegrid-control-plane","uptime":100},
                  {"clientUsername":"#client-username","uptime":310760}
                ]}
                """));
        server.createContext("/SEMP/v2/monitor/msgVpns/pulsegrid", exchange -> json(exchange,
                "{\"data\":{\"state\":\"up\",\"averageRxMsgRate\":8.4,\"averageTxMsgRate\":8.1}}"));
        server.start();

        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject(any(String.class), eq(Integer.class))).thenReturn(2);
        BrokerStatusService service = new BrokerStatusService(new ObjectMapper(), jdbc,
                "http://localhost:" + server.getAddress().getPort() + "/SEMP/v2/config", "pulsegrid",
                "admin", "admin", "http://localhost:8081", 5);

        var result = service.status(true);
        assertThat(result.connection()).isEqualTo("CONNECTED");
        assertThat(result.health()).isEqualTo("ATTENTION_REQUIRED");
        assertThat(result.queuedMessages()).isEqualTo(3);
        assertThat(result.deliveryIncidents()).isEqualTo(2);
        assertThat(result.connectedConsumers()).isEqualTo(7);
        assertThat(result.expectedConsumers()).isEqualTo(7);
        assertThat(result.ingressRate()).isEqualTo(8.4);
        assertThat(result.uptimeSeconds()).isEqualTo(310760);
    }

    private static void json(HttpExchange exchange, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
