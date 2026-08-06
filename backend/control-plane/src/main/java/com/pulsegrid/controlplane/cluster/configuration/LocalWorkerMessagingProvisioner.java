package com.pulsegrid.controlplane.cluster.configuration;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;

@Component
public class LocalWorkerMessagingProvisioner {
    private final HttpClient client;
    private final ObjectMapper mapper;
    private final String baseUrl;
    private final String vpn;
    private final String authorization;
    private final boolean enabled;

    public LocalWorkerMessagingProvisioner(
            ObjectMapper mapper,
            @Value("${pulsegrid.local-topology.solace-semp-base-url:http://localhost:8081/SEMP/v2/config}") String baseUrl,
            @Value("${pulsegrid.messaging.solace.vpn:pulsegrid}") String vpn,
            @Value("${pulsegrid.local-topology.solace-admin-username:admin}") String username,
            @Value("${pulsegrid.local-topology.solace-admin-password:admin}") String password,
            @Value("${pulsegrid.local-topology.runtime-management-enabled:false}") boolean enabled) {
        this.mapper = mapper;
        this.baseUrl = baseUrl.replaceAll("/+$", "");
        this.vpn = vpn;
        this.authorization = "Basic " + Base64.getEncoder()
                .encodeToString((username + ":" + password).getBytes(StandardCharsets.UTF_8));
        this.enabled = enabled;
        this.client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    public boolean ensureWorker(String region, String workerName) {
        if (!enabled) return false;
        String queue = "q.pulsegrid.worker." + region + "." + workerName;
        String queuePath = "/msgVpns/" + vpn + "/queues/" + queue;
        Map<String, Object> queuePayload = Map.ofEntries(
                Map.entry("msgVpnName", vpn), Map.entry("queueName", queue),
                Map.entry("accessType", "exclusive"), Map.entry("deadMsgQueue", "q.pulsegrid.dlq"),
                Map.entry("egressEnabled", true), Map.entry("ingressEnabled", true),
                Map.entry("maxBindCount", 1), Map.entry("maxMsgSpoolUsage", 100),
                Map.entry("maxRedeliveryCount", 5), Map.entry("permission", "consume"),
                Map.entry("consumerAckPropagationEnabled", true), Map.entry("deliveryCountEnabled", true),
                Map.entry("redeliveryEnabled", true), Map.entry("respectDmqEligibleEnabled", true),
                Map.entry("rejectMsgToSenderOnDiscardBehavior", "when-queue-enabled"));
        int status = request("GET", queuePath, null);
        boolean created = false;
        if (status == 404 || status == 400) {
            requireSuccess(request("POST", "/msgVpns/" + vpn + "/queues", queuePayload),
                    "create command queue for " + workerName);
            created = true;
        } else {
            requireSuccess(status, "inspect command queue for " + workerName);
        }
        for (String action : new String[]{"run-attempt", "cancel-attempt", "restart"}) {
            ensureSubscription(queue, "pulsegrid/command/worker/" + region + "/" + workerName + "/" + action + "/v1");
        }
        return created;
    }

    public void removeWorker(String region, String workerName) {
        if (!enabled) return;
        String queue = "q.pulsegrid.worker." + region + "." + workerName;
        int status = request("DELETE", "/msgVpns/" + vpn + "/queues/" + queue, null);
        if (status != 404) requireSuccess(status, "remove command queue for " + workerName);
    }

    private void ensureSubscription(String queue, String topic) {
        String collection = "/msgVpns/" + vpn + "/queues/" + queue + "/subscriptions";
        int status = request("POST", collection, Map.of(
                "msgVpnName", vpn, "queueName", queue, "subscriptionTopic", topic));
        if (status != 400 && status != 409) requireSuccess(status, "subscribe " + queue + " to " + topic);
    }

    private int request(String method, String path, Object body) {
        try {
            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(baseUrl + path))
                    .timeout(Duration.ofSeconds(8))
                    .header("Authorization", authorization)
                    .header("Accept", "application/json");
            if (body == null) request.method(method, HttpRequest.BodyPublishers.noBody());
            else request.header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)));
            return client.send(request.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
        } catch (Exception exception) {
            throw new IllegalStateException("Could not provision worker messaging.", exception);
        }
    }

    private void requireSuccess(int status, String operation) {
        if (status < 200 || status >= 300) {
            throw new IllegalStateException("Could not " + operation + " (Solace SEMP HTTP " + status + ").");
        }
    }
}
