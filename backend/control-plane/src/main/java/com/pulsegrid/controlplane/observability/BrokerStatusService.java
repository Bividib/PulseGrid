package com.pulsegrid.controlplane.observability;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;

@Service
public class BrokerStatusService {
    private static final Duration CACHE_DURATION = Duration.ofSeconds(30);
    private final ObjectMapper mapper;
    private final JdbcTemplate jdbc;
    private final HttpClient client;
    private final String monitorBaseUrl;
    private final String vpn;
    private final String authorization;
    private final String brokerManagerUrl;
    private final int coreConsumerCount;
    private BrokerStatusSnapshot cached;

    public BrokerStatusService(
            ObjectMapper mapper,
            JdbcTemplate jdbc,
            @Value("${pulsegrid.local-topology.solace-semp-base-url:http://localhost:8081/SEMP/v2/config}") String sempBaseUrl,
            @Value("${pulsegrid.messaging.solace.vpn:pulsegrid}") String vpn,
            @Value("${pulsegrid.local-topology.solace-admin-username:admin}") String username,
            @Value("${pulsegrid.local-topology.solace-admin-password:admin}") String password,
            @Value("${pulsegrid.local-topology.solace-broker-manager-url:http://localhost:8081}") String brokerManagerUrl,
            @Value("${pulsegrid.messaging.expected-core-consumers:4}") int coreConsumerCount) {
        this.mapper = mapper;
        this.jdbc = jdbc;
        this.monitorBaseUrl = sempBaseUrl.replaceAll("/config/?$", "/monitor").replaceAll("/+$", "");
        this.vpn = vpn;
        this.authorization = "Basic " + Base64.getEncoder().encodeToString((username + ":" + password).getBytes(StandardCharsets.UTF_8));
        this.brokerManagerUrl = brokerManagerUrl;
        this.coreConsumerCount = coreConsumerCount;
        this.client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();
    }

    public synchronized BrokerStatusSnapshot status(boolean forceRefresh) {
        Instant now = Instant.now();
        if (!forceRefresh && cached != null && cached.lastSuccessfulAt() != null
                && Duration.between(cached.lastSuccessfulAt(), now).compareTo(CACHE_DURATION) < 0) return cached;
        try {
            BrokerStatusSnapshot fresh = load(now);
            cached = fresh;
            return fresh;
        } catch (Exception exception) {
            if (cached != null) {
                return new BrokerStatusSnapshot("STALE", "UNAVAILABLE", cached.messageVpn(), cached.vpnState(),
                        cached.ingressRate(), cached.egressRate(), cached.queuedMessages(), cached.deliveryIncidents(),
                        cached.connectedConsumers(), cached.expectedConsumers(), cached.uptimeSeconds(), now,
                        cached.lastSuccessfulAt(), true, brokerManagerUrl);
            }
            return new BrokerStatusSnapshot("UNAVAILABLE", "UNAVAILABLE", vpn, "unknown", 0, 0, 0, 0,
                    0, expectedConsumers(), null, now, null, false, brokerManagerUrl);
        }
    }

    private BrokerStatusSnapshot load(Instant now) throws Exception {
        JsonNode vpnData = get("/msgVpns/" + segment(vpn)).path("data");
        JsonNode queueResponse = get("/msgVpns/" + segment(vpn) + "/queues?count=100&select=queueName,msgs.count");
        JsonNode clientData = get("/msgVpns/" + segment(vpn) + "/clients?count=100").path("data");
        long queued = 0;
        long incidents = 0;
        JsonNode queues = queueResponse.path("data");
        JsonNode collections = queueResponse.path("collections");
        for (int index = 0; index < queues.size(); index++) {
            String queueName = queues.path(index).path("queueName").asText();
            long count = collections.path(index).path("msgs").path("count").asLong(0);
            if ("q.pulsegrid.dlq".equals(queueName)) incidents += count;
            else if (queueName.startsWith("q.pulsegrid.")) queued += count;
        }
        int connected = 0;
        Long uptime = null;
        for (JsonNode brokerClient : clientData) {
            String username = brokerClient.path("clientUsername").asText();
            long clientUptime = brokerClient.path("uptime").asLong(0);
            if ("#client-username".equals(username)) uptime = Math.max(uptime == null ? 0 : uptime, clientUptime);
            else if (username.startsWith("pulsegrid-")) connected++;
        }
        int expected = expectedConsumers();
        boolean vpnUp = "up".equalsIgnoreCase(vpnData.path("state").asText());
        String health = vpnUp && incidents == 0 && connected >= expected ? "HEALTHY" : "ATTENTION_REQUIRED";
        return new BrokerStatusSnapshot(health, "CONNECTED", vpn, vpnData.path("state").asText("unknown"),
                vpnData.path("averageRxMsgRate").asDouble(), vpnData.path("averageTxMsgRate").asDouble(),
                queued, incidents, connected, expected, uptime, now, now, false, brokerManagerUrl);
    }

    private int expectedConsumers() {
        Integer workers = jdbc.queryForObject("SELECT count(*) FROM workers WHERE retired_at IS NULL AND status <> 'KILLED'", Integer.class);
        return coreConsumerCount + (workers == null ? 0 : workers);
    }

    private JsonNode get(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(monitorBaseUrl + path)).timeout(Duration.ofSeconds(8))
                .header("Authorization", authorization).header("Accept", "application/json").GET().build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300) throw new IllegalStateException("SEMP request failed");
        return mapper.readTree(response.body());
    }

    private static String segment(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    public record BrokerStatusSnapshot(String health, String connection, String messageVpn, String vpnState,
                                       double ingressRate, double egressRate, long queuedMessages,
                                       long deliveryIncidents, int connectedConsumers, int expectedConsumers,
                                       Long uptimeSeconds, Instant generatedAt, Instant lastSuccessfulAt,
                                       boolean stale, String brokerManagerUrl) {}
}
