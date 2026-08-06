package com.pulsegrid.controlplane.observability;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.jms.BytesMessage;
import jakarta.jms.Connection;
import jakarta.jms.ConnectionFactory;
import jakarta.jms.DeliveryMode;
import jakarta.jms.Message;
import jakarta.jms.MessageConsumer;
import jakarta.jms.MessageProducer;
import jakarta.jms.Queue;
import jakarta.jms.QueueBrowser;
import jakarta.jms.Session;
import jakarta.jms.TextMessage;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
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
import java.util.ArrayList;
import java.util.Base64;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

@Service
public class BrokerManagementService {
    private static final String DLQ = "q.pulsegrid.dlq";
    private static final int MAX_BROWSED_MESSAGES = 1_000;
    private final ObjectMapper mapper;
    private final JdbcTemplate jdbc;
    private final ObjectProvider<ConnectionFactory> connections;
    private final HttpClient client;
    private final String monitorBaseUrl;
    private final String vpn;
    private final String authorization;
    private final String brokerManagerUrl;

    public BrokerManagementService(ObjectMapper mapper, JdbcTemplate jdbc,
            @Qualifier("jmsPublisherConnectionFactory") ObjectProvider<ConnectionFactory> connections,
            @Value("${pulsegrid.local-topology.solace-semp-base-url:http://localhost:8081/SEMP/v2/config}") String sempBaseUrl,
            @Value("${pulsegrid.messaging.solace.vpn:pulsegrid}") String vpn,
            @Value("${pulsegrid.local-topology.solace-admin-username:admin}") String username,
            @Value("${pulsegrid.local-topology.solace-admin-password:admin}") String password,
            @Value("${pulsegrid.local-topology.solace-broker-manager-url:http://localhost:8081}") String brokerManagerUrl) {
        this.mapper = mapper;
        this.jdbc = jdbc;
        this.connections = connections;
        this.monitorBaseUrl = sempBaseUrl.replaceAll("/config/?$", "/monitor").replaceAll("/+$", "");
        this.vpn = vpn;
        this.authorization = "Basic " + Base64.getEncoder().encodeToString((username + ":" + password).getBytes(StandardCharsets.UTF_8));
        this.brokerManagerUrl = brokerManagerUrl;
        this.client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();
    }

    public QueuePage queues(String query) {
        try {
            JsonNode response = get("/msgVpns/" + segment(vpn) + "/queues?count=100&select=queueName,bindRequestCount,msgs.count");
            List<QueueSummary> items = new ArrayList<>();
            JsonNode data = response.path("data");
            JsonNode collections = response.path("collections");
            String needle = query == null ? "" : query.trim().toLowerCase();
            for (int i = 0; i < data.size(); i++) {
                JsonNode queue = data.path(i);
                String name = queue.path("queueName").asText();
                if (!name.startsWith("q.pulsegrid.") || !name.toLowerCase().contains(needle)) continue;
                long depth = collections.path(i).path("msgs").path("count").asLong();
                int consumers = get("/msgVpns/" + segment(vpn) + "/queues/" + segment(name) + "/txFlows?count=100")
                        .path("meta").path("count").asInt(0);
                boolean incident = DLQ.equals(name);
                items.add(new QueueSummary(name, depth, consumers, queueType(name),
                        incident ? "MANUAL_REVIEW" : "ACTIVE", incident));
            }
            items.sort((left, right) -> {
                if (left.deliveryIncident() != right.deliveryIncident()) return left.deliveryIncident() ? 1 : -1;
                return left.name().compareTo(right.name());
            });
            return new QueuePage(items, brokerManagerUrl, Instant.now());
        } catch (Exception exception) {
            throw new IllegalStateException("Broker queue inventory is unavailable.", exception);
        }
    }

    public MessagePage messages(String queueName, String query, String type, int page, int size) {
        requireQueueName(queueName);
        int safeSize = Math.max(1, Math.min(size, 50));
        int safePage = Math.max(0, page);
        List<BrokerMessage> matches = browse(queueName, query, type);
        int from = Math.min(safePage * safeSize, matches.size());
        int to = Math.min(from + safeSize, matches.size());
        return new MessagePage(matches.subList(from, to), safePage, safeSize, matches.size(),
                Math.max(1, (int) Math.ceil(matches.size() / (double) safeSize)), matches.size() >= MAX_BROWSED_MESSAGES);
    }

    public BrokerMessage message(String queueName, String messageId) {
        requireQueueName(queueName);
        return browse(queueName, null, null).stream().filter(item -> item.messageId().equals(messageId)).findFirst()
                .orElseThrow(() -> new NoSuchElementException("The broker message is no longer available."));
    }

    public OperationResult delete(UUID actor, String queueName, String messageId) {
        requireQueueName(queueName);
        ConnectionFactory factory = requiredFactory();
        try (Connection connection = factory.createConnection(); Session session = connection.createSession(false, Session.CLIENT_ACKNOWLEDGE)) {
            connection.start();
            Queue queue = session.createQueue(queueName);
            try (MessageConsumer consumer = session.createConsumer(queue, selector(messageId))) {
                Message message = consumer.receive(2_000);
                if (message == null) throw new NoSuchElementException("The broker message is no longer available.");
                String correlationId = message.getJMSCorrelationID();
                message.acknowledge();
                audit(actor, "DELETE", queueName, null, messageId, correlationId, "SUCCEEDED", "Broker message permanently removed.");
                return new OperationResult("SUCCEEDED", "The broker message was permanently deleted.", false);
            }
        } catch (NoSuchElementException exception) {
            throw exception;
        } catch (Exception exception) {
            audit(actor, "DELETE", queueName, null, messageId, null, "FAILED", safeMessage(exception));
            throw new IllegalStateException("The broker message could not be deleted.", exception);
        }
    }

    public OperationResult retry(UUID actor, String queueName, String messageId, String destinationQueue) {
        if (!DLQ.equals(queueName)) throw new IllegalArgumentException("Retry delivery is only available for delivery incidents.");
        requireQueueName(destinationQueue);
        if (DLQ.equals(destinationQueue) || queues("").items().stream().noneMatch(item -> item.name().equals(destinationQueue))) {
            throw new IllegalArgumentException("Select an active PulseGrid destination queue.");
        }
        ConnectionFactory factory = requiredFactory();
        String correlationId = null;
        try (Connection connection = factory.createConnection();
             Session browseSession = connection.createSession(false, Session.AUTO_ACKNOWLEDGE);
             Session sendSession = connection.createSession(false, Session.AUTO_ACKNOWLEDGE)) {
            connection.start();
            Message original;
            try (QueueBrowser browser = browseSession.createBrowser(browseSession.createQueue(queueName), selector(messageId))) {
                Enumeration<?> enumeration = browser.getEnumeration();
                if (!enumeration.hasMoreElements()) throw new NoSuchElementException("The broker message is no longer available.");
                original = (Message) enumeration.nextElement();
            }
            BrokerMessage candidate = describe(queueName, original);
            if (!candidate.retryAllowed()) throw new IllegalArgumentException(candidate.retryReason());
            if (!destinationQueue.equals(candidate.suggestedDestination())) {
                throw new IllegalArgumentException("Retry this message only to its validated worker destination.");
            }
            correlationId = original.getJMSCorrelationID();
            Message copy = copyMessage(sendSession, original);
            try (MessageProducer producer = sendSession.createProducer(sendSession.createQueue(destinationQueue))) {
                producer.setDeliveryMode(DeliveryMode.PERSISTENT);
                producer.send(copy);
            }
        } catch (NoSuchElementException exception) {
            throw exception;
        } catch (Exception exception) {
            audit(actor, "RETRY_DELIVERY", queueName, destinationQueue, messageId, correlationId, "FAILED", safeMessage(exception));
            throw new IllegalStateException("The message could not be published to the destination queue.", exception);
        }

        try {
            deleteOriginal(factory, queueName, messageId);
            audit(actor, "RETRY_DELIVERY", queueName, destinationQueue, messageId, correlationId, "SUCCEEDED", "Published and removed from the delivery-incident queue.");
            return new OperationResult("SUCCEEDED", "Delivery was retried successfully.", false);
        } catch (Exception exception) {
            audit(actor, "RETRY_DELIVERY", queueName, destinationQueue, messageId, correlationId, "PARTIAL_SUCCESS", safeMessage(exception));
            return new OperationResult("PARTIAL_SUCCESS",
                    "The message was published, but the original could not be removed. Manual cleanup may be required.", true);
        }
    }

    private void deleteOriginal(ConnectionFactory factory, String queueName, String messageId) throws Exception {
        try (Connection connection = factory.createConnection(); Session session = connection.createSession(false, Session.CLIENT_ACKNOWLEDGE)) {
            connection.start();
            try (MessageConsumer consumer = session.createConsumer(session.createQueue(queueName), selector(messageId))) {
                Message message = consumer.receive(2_000);
                if (message == null) throw new NoSuchElementException("Original message was not found after retry.");
                message.acknowledge();
            }
        }
    }

    private List<BrokerMessage> browse(String queueName, String query, String type) {
        long queueDepth = queueDepth(queueName);
        if (queueDepth == 0) return List.of();
        ConnectionFactory factory = requiredFactory();
        String needle = query == null ? "" : query.trim().toLowerCase();
        String typeFilter = type == null ? "" : type.trim();
        List<BrokerMessage> items = new ArrayList<>();
        long browseLimit = Math.min(queueDepth, MAX_BROWSED_MESSAGES);
        long browsed = 0;
        try (Connection connection = factory.createConnection(); Session session = connection.createSession(false, Session.AUTO_ACKNOWLEDGE)) {
            connection.start();
            try (QueueBrowser browser = session.createBrowser(session.createQueue(queueName))) {
                Enumeration<?> enumeration = browser.getEnumeration();
                while (browsed < browseLimit && enumeration.hasMoreElements()) {
                    Message message = (Message) enumeration.nextElement();
                    browsed++;
                    BrokerMessage item = describe(queueName, message);
                    if (!typeFilter.isBlank() && !typeFilter.equalsIgnoreCase(item.messageType())) continue;
                    String haystack = (item.messageType() + " " + item.destination() + " " + item.messageId() + " "
                            + nullToEmpty(item.correlationId()) + " " + nullToEmpty(item.jobId())).toLowerCase();
                    if (needle.isBlank() || haystack.contains(needle)) items.add(item);
                }
            }
            items.sort((a, b) -> b.receivedAt().compareTo(a.receivedAt()));
            return items;
        } catch (Exception exception) {
            throw new IllegalStateException("Messages in this queue could not be browsed.", exception);
        }
    }

    private long queueDepth(String queueName) {
        try {
            JsonNode response = get("/msgVpns/" + segment(vpn) + "/queues/" + segment(queueName)
                    + "?select=queueName,msgs.count");
            return response.path("collections").path("msgs").path("count").asLong();
        } catch (Exception exception) {
            throw new IllegalStateException("The queue depth could not be read before browsing messages.", exception);
        }
    }

    private BrokerMessage describe(String queueName, Message message) throws Exception {
        String payload = payload(message);
        JsonNode json = parse(payload);
        Map<String, String> properties = new LinkedHashMap<>();
        Enumeration<?> names = message.getPropertyNames();
        while (names.hasMoreElements()) {
            String name = names.nextElement().toString();
            Object value = message.getObjectProperty(name);
            if (value != null) properties.put(name, value.toString());
        }
        String messageType = first(properties.get("pulsegrid_message_type"), jsonText(json, "eventType"), "Unknown message");
        String jobId = findId(json, "jobId");
        String attemptId = findId(json, "attemptId");
        String worker = first(findId(json, "workerName"), findId(json, "workerId"), null);
        String region = findId(json, "region");
        String original = properties.get("pulsegrid_original_destination");
        String destination = DLQ.equals(queueName) ? first(properties.get("pulsegrid_original_destination"), topic(message), "Unknown") : first(jobId, topic(message), queueName);
        Instant received = message.getJMSTimestamp() > 0 ? Instant.ofEpochMilli(message.getJMSTimestamp()) : Instant.EPOCH;
        int deliveryCount = intProperty(message, "JMSXDeliveryCount", message.getJMSRedelivered() ? 2 : 1);
        RetryAssessment retry = DLQ.equals(queueName) ? assessRetry(messageType, json)
                : new RetryAssessment(false, "Retry delivery is only available for quarantined messages.", null);
        return new BrokerMessage(message.getJMSMessageID(), message.getJMSCorrelationID(), queueName, original,
                destination, messageType, received, deliveryCount, payload.getBytes(StandardCharsets.UTF_8).length,
                payload, json != null, jobId, attemptId, worker, region, properties,
                DLQ.equals(queueName) ? "QUARANTINED" : "QUEUED", retry.allowed(), retry.reason(), retry.destination());
    }

    RetryAssessment assessRetry(String messageType, JsonNode json) {
        if (json == null) return blocked("The payload is not valid JSON and cannot be validated safely.");
        return switch (messageType) {
            case "command.worker.restart" -> assessRestart(json);
            case "command.worker.run-attempt" -> assessRunAttempt(json);
            default -> blocked("This message type does not have a safe retry policy.");
        };
    }

    private RetryAssessment assessRestart(JsonNode json) {
        UUID operationId = uuid(findId(json, "operationId"));
        UUID workerId = uuid(findId(json, "workerId"));
        if (operationId == null || workerId == null) {
            return blocked("The restart command is missing its operation or worker identifier.");
        }
        List<RestartRetryContext> matches = jdbc.query("""
                SELECT operation.state,operation.requested_at,worker.status,worker.routing_enabled,
                       worker.name,cluster.region,operation.target_id
                FROM administrative_operations operation
                JOIN workers worker ON worker.id=operation.target_id
                JOIN clusters cluster ON cluster.id=worker.cluster_id
                WHERE operation.id=? AND operation.operation_type='WORKER_RESTART'
                """, (rs, row) -> new RestartRetryContext(rs.getString(1), rs.getTimestamp(2).toInstant(),
                        rs.getString(3), rs.getBoolean(4), rs.getString(5), rs.getString(6), rs.getObject(7, UUID.class)), operationId);
        if (matches.isEmpty()) return blocked("No matching restart operation exists in PostgreSQL.");
        RestartRetryContext context = matches.getFirst();
        if (!workerId.equals(context.workerId())) return blocked("The command does not match the restart operation's worker.");
        if (!"RUNNING".equals(context.operationState())) {
            return blocked("The restart operation is already " + context.operationState().toLowerCase().replace('_', ' ') + ".");
        }
        if (context.requestedAt().isBefore(Instant.now().minusSeconds(90))) {
            return blocked("The restart operation has exceeded its 90-second execution window.");
        }
        if (!List.of("RESTART_QUEUED", "RESTARTING").contains(context.workerState())) {
            return blocked("The worker is now " + context.workerState().toLowerCase().replace('_', ' ') + ", so this restart command is stale.");
        }
        return allowed(workerQueue(context.region(), context.workerName()));
    }

    private RetryAssessment assessRunAttempt(JsonNode json) {
        UUID jobId = uuid(findId(json, "jobId"));
        UUID attemptId = uuid(findId(json, "attemptId"));
        UUID workerId = uuid(findId(json, "workerId"));
        String generation = findId(json, "assignmentGeneration");
        String fencingToken = findId(json, "fencingToken");
        if (jobId == null || attemptId == null || workerId == null || generation == null || fencingToken == null) {
            return blocked("The run command is missing assignment data and cannot be correlated safely.");
        }
        int assignmentGeneration;
        try { assignmentGeneration = Integer.parseInt(generation); }
        catch (NumberFormatException exception) { return blocked("The run command has an invalid assignment generation."); }
        List<RunRetryContext> matches = jdbc.query("""
                SELECT attempt.status,job.status,attempt.assignment_generation,attempt.fencing_token,
                       attempt.worker_id,worker.name,cluster.region,worker.status,worker.routing_enabled,
                       job.current_attempt_id,attempt.lease_expires_at
                FROM job_attempts attempt
                JOIN jobs job ON job.id=attempt.job_id
                JOIN workers worker ON worker.id=attempt.worker_id
                JOIN clusters cluster ON cluster.id=worker.cluster_id
                WHERE attempt.id=? AND attempt.job_id=?
                """, (rs, row) -> new RunRetryContext(rs.getString(1), rs.getString(2), rs.getInt(3),
                        rs.getString(4), rs.getObject(5, UUID.class), rs.getString(6), rs.getString(7),
                        rs.getString(8), rs.getBoolean(9), rs.getObject(10, UUID.class),
                        rs.getTimestamp(11) == null ? null : rs.getTimestamp(11).toInstant()), attemptId, jobId);
        if (matches.isEmpty()) return blocked("No matching job attempt exists in PostgreSQL.");
        RunRetryContext context = matches.getFirst();
        if (!attemptId.equals(context.currentAttemptId()) || !"ASSIGNED".equals(context.attemptState())
                || !"SCHEDULED".equals(context.jobState())) {
            return blocked("The job no longer expects this attempt to start.");
        }
        if (!workerId.equals(context.workerId()) || assignmentGeneration != context.assignmentGeneration()
                || !fencingToken.equals(context.fencingToken())) {
            return blocked("The command no longer matches the attempt's current fenced assignment.");
        }
        if (context.leaseExpiresAt() == null || !context.leaseExpiresAt().isAfter(Instant.now())) {
            return blocked("The attempt assignment lease has expired.");
        }
        if (!"READY".equals(context.workerState()) || !context.routingEnabled()) {
            return blocked("The assigned worker is not ready to accept this attempt.");
        }
        return allowed(workerQueue(context.region(), context.workerName()));
    }

    private static RetryAssessment allowed(String destination) {
        return new RetryAssessment(true, "Live PostgreSQL state still matches this command.", destination);
    }

    private static RetryAssessment blocked(String reason) { return new RetryAssessment(false, reason, null); }
    private static UUID uuid(String value) {
        try { return value == null ? null : UUID.fromString(value); }
        catch (IllegalArgumentException ignored) { return null; }
    }
    private static String workerQueue(String region, String workerName) {
        return "q.pulsegrid.worker." + region + "." + workerName;
    }

    private Message copyMessage(Session session, Message original) throws Exception {
        Message copy;
        if (original instanceof TextMessage text) copy = session.createTextMessage(text.getText());
        else if (original instanceof BytesMessage bytes) {
            bytes.reset();
            byte[] value = new byte[(int) bytes.getBodyLength()];
            bytes.readBytes(value);
            BytesMessage target = session.createBytesMessage();
            target.writeBytes(value);
            copy = target;
        } else copy = session.createTextMessage(payload(original));
        copy.setJMSCorrelationID(original.getJMSCorrelationID());
        Enumeration<?> names = original.getPropertyNames();
        while (names.hasMoreElements()) {
            String name = names.nextElement().toString();
            if (name.startsWith("JMSX") || name.startsWith("Solace_JMS")) continue;
            try { copy.setObjectProperty(name, original.getObjectProperty(name)); } catch (Exception ignored) { }
        }
        copy.setStringProperty("pulsegrid_retried_from", DLQ);
        copy.setStringProperty("pulsegrid_original_message_id", original.getJMSMessageID());
        return copy;
    }

    private String payload(Message message) throws Exception {
        if (message instanceof TextMessage text) return nullToEmpty(text.getText());
        if (message instanceof BytesMessage bytes) {
            bytes.reset();
            byte[] value = new byte[(int) Math.min(bytes.getBodyLength(), 1_048_576)];
            int read = bytes.readBytes(value);
            return new String(value, 0, Math.max(0, read), StandardCharsets.UTF_8);
        }
        return "";
    }

    private JsonNode parse(String value) {
        try { return value.isBlank() ? null : mapper.readTree(value); } catch (Exception ignored) { return null; }
    }

    private String findId(JsonNode root, String name) {
        if (root == null) return null;
        JsonNode direct = root.get(name);
        if (direct != null && direct.isValueNode()) return direct.asText();
        for (JsonNode child : root) {
            String value = findId(child, name);
            if (value != null && !value.isBlank()) return value;
        }
        return null;
    }

    private String jsonText(JsonNode root, String name) {
        return root != null && root.path(name).isValueNode() ? root.path(name).asText(null) : null;
    }

    private String topic(Message message) {
        try { return message.getJMSDestination() == null ? null : message.getJMSDestination().toString(); }
        catch (Exception ignored) { return null; }
    }

    private int intProperty(Message message, String name, int fallback) {
        try { return message.propertyExists(name) ? message.getIntProperty(name) : fallback; }
        catch (Exception ignored) { return fallback; }
    }

    private ConnectionFactory requiredFactory() {
        ConnectionFactory factory = connections.getIfAvailable();
        if (factory == null) throw new IllegalStateException("Broker message browsing is unavailable because JMS messaging is disabled.");
        return factory;
    }

    private void requireQueueName(String name) {
        if (name == null || !name.matches("q\\.pulsegrid\\.[a-zA-Z0-9._-]+")) throw new IllegalArgumentException("Invalid PulseGrid queue.");
    }

    private void audit(UUID actor, String operation, String source, String destination, String messageId,
            String correlationId, String outcome, String detail) {
        jdbc.update("""
                INSERT INTO broker_message_operations
                    (id,actor_id,operation_type,source_queue,destination_queue,message_id,correlation_id,outcome,detail,created_at)
                VALUES (?,?,?,?,?,?,?,?,?,?)
                """, UUID.randomUUID(), actor, operation, source, destination, messageId, correlationId, outcome,
                detail == null ? "" : detail.substring(0, Math.min(detail.length(), 1_000)), java.sql.Timestamp.from(Instant.now()));
    }

    private JsonNode get(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(monitorBaseUrl + path)).timeout(Duration.ofSeconds(8))
                .header("Authorization", authorization).header("Accept", "application/json").GET().build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300) throw new IllegalStateException("SEMP request failed");
        return mapper.readTree(response.body());
    }

    private static String selector(String id) { return "JMSMessageID = '" + id.replace("'", "''") + "'"; }
    private static String segment(String value) { return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20"); }
    private static String queueType(String name) {
        if (DLQ.equals(name)) return "Delivery incidents";
        if (name.contains(".worker.")) return "Worker command";
        if (name.contains(".cluster.")) return "Application";
        return "System";
    }
    private static String first(String... values) { for (String value : values) if (value != null && !value.isBlank()) return value; return null; }
    private static String nullToEmpty(String value) { return value == null ? "" : value; }
    private static String safeMessage(Exception exception) { return exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage(); }

    public record QueueSummary(String name, long depth, int consumers, String type, String state, boolean deliveryIncident) {}
    public record QueuePage(List<QueueSummary> items, String brokerManagerUrl, Instant generatedAt) {}
    public record MessagePage(List<BrokerMessage> items, int page, int size, int totalItems, int totalPages, boolean truncated) {}
    public record BrokerMessage(String messageId, String correlationId, String currentQueue, String originalDestination,
            String destination, String messageType, Instant receivedAt, int deliveryCount, long payloadSize,
            String payload, boolean jsonPayload, String jobId, String attemptId, String worker, String region,
            Map<String, String> properties, String state, boolean retryAllowed, String retryReason,
            String suggestedDestination) {}
    record RetryAssessment(boolean allowed, String reason, String destination) {}
    private record RestartRetryContext(String operationState, Instant requestedAt, String workerState,
            boolean routingEnabled, String workerName, String region, UUID workerId) {}
    private record RunRetryContext(String attemptState, String jobState, int assignmentGeneration,
            String fencingToken, UUID workerId, String workerName, String region, String workerState,
            boolean routingEnabled, UUID currentAttemptId, Instant leaseExpiresAt) {}
    public record OperationResult(String status, String message, boolean manualCleanupRequired) {}
}
