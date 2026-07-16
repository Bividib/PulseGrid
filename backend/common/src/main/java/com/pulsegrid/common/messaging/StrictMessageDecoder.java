package com.pulsegrid.common.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulsegrid.common.events.EventEnvelope;

import java.nio.charset.StandardCharsets;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;

public final class StrictMessageDecoder {
    private static final List<String> REQUIRED_ENVELOPE_FIELDS = List.of(
            "eventId", "eventType", "version", "correlationId", "occurredAt", "payload"
    );
    private static final Set<String> LEGACY_HEARTBEAT_FIELDS = Set.of(
            "workerId",
            "region",
            "heartbeatSequence",
            "status",
            "availableCpu",
            "availableMemoryMb",
            "availableVramMb",
            "runningAttemptId",
            "tags",
            "observedAt"
    );

    private final ObjectMapper objectMapper;

    public StrictMessageDecoder(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public <T> EventEnvelope<T> decode(
            String body,
            String destination,
            String expectedType,
            Class<T> payloadType
    ) {
        BodyMetadata metadata = BodyMetadata.from(body);
        JsonNode root = parseObject(body, destination, metadata);
        String declaredType = textValue(root, "eventType");
        String declaredVersion = textValue(root, "version");

        List<String> missingFields = missingEnvelopeFields(root);
        if (!missingFields.isEmpty()) {
            throw failure(
                    MessageDecodeFailure.MISSING_ENVELOPE_FIELDS,
                    destination,
                    declaredType,
                    declaredVersion,
                    missingFields,
                    metadata,
                    null
            );
        }
        if (!expectedType.equals(declaredType)) {
            throw failure(
                    MessageDecodeFailure.UNSUPPORTED_TYPE,
                    destination,
                    declaredType,
                    declaredVersion,
                    List.of(),
                    metadata,
                    null
            );
        }
        if (!"v1".equals(declaredVersion)) {
            throw failure(
                    MessageDecodeFailure.UNSUPPORTED_VERSION,
                    destination,
                    declaredType,
                    declaredVersion,
                    List.of(),
                    metadata,
                    null
            );
        }

        JavaType envelopeType = objectMapper.getTypeFactory()
                .constructParametricType(EventEnvelope.class, payloadType);
        try {
            return objectMapper.readerFor(envelopeType).readValue(root);
        } catch (IOException | IllegalArgumentException exception) {
            MessageDecodeFailure classification = envelopeMetadataLooksValid(root)
                    ? MessageDecodeFailure.INVALID_TYPED_PAYLOAD
                    : MessageDecodeFailure.INVALID_ENVELOPE;
            throw failure(
                    classification,
                    destination,
                    declaredType,
                    declaredVersion,
                    List.of(),
                    metadata,
                    exception
            );
        }
    }

    public String declaredType(String body, String destination, Set<String> supportedTypes) {
        BodyMetadata metadata = BodyMetadata.from(body);
        JsonNode root = parseObject(body, destination, metadata);
        String declaredType = textValue(root, "eventType");
        String declaredVersion = textValue(root, "version");
        List<String> missingFields = missingEnvelopeFields(root);
        if (!missingFields.isEmpty()) {
            throw failure(
                    MessageDecodeFailure.MISSING_ENVELOPE_FIELDS,
                    destination,
                    declaredType,
                    declaredVersion,
                    missingFields,
                    metadata,
                    null
            );
        }
        if (!"v1".equals(declaredVersion)) {
            throw failure(
                    MessageDecodeFailure.UNSUPPORTED_VERSION,
                    destination,
                    declaredType,
                    declaredVersion,
                    List.of(),
                    metadata,
                    null
            );
        }
        if (!supportedTypes.contains(declaredType)) {
            throw failure(
                    MessageDecodeFailure.UNSUPPORTED_TYPE,
                    destination,
                    declaredType,
                    declaredVersion,
                    List.of(),
                    metadata,
                    null
            );
        }
        return declaredType;
    }

    public boolean isKnownLegacyHeartbeat(String body, String destination) {
        BodyMetadata metadata = BodyMetadata.from(body);
        JsonNode root = parseObject(body, destination, metadata);
        if (!root.properties().stream().map(java.util.Map.Entry::getKey).collect(java.util.stream.Collectors.toSet())
                .equals(LEGACY_HEARTBEAT_FIELDS)) {
            return false;
        }
        return root.path("workerId").isTextual()
                && root.path("region").isTextual()
                && root.path("heartbeatSequence").canConvertToLong()
                && root.path("status").isTextual()
                && root.path("availableCpu").canConvertToInt()
                && root.path("availableMemoryMb").canConvertToInt()
                && nullableInteger(root.get("availableVramMb"))
                && nullableText(root.get("runningAttemptId"))
                && root.path("tags").isObject()
                && root.path("observedAt").isTextual();
    }

    private JsonNode parseObject(String body, String destination, BodyMetadata metadata) {
        try {
            JsonNode root = objectMapper.readTree(body);
            if (root == null || !root.isObject()) {
                throw failure(
                        MessageDecodeFailure.MALFORMED_JSON,
                        destination,
                        null,
                        null,
                        List.of(),
                        metadata,
                        null
                );
            }
            return root;
        } catch (JsonProcessingException exception) {
            throw failure(
                    MessageDecodeFailure.MALFORMED_JSON,
                    destination,
                    null,
                    null,
                    List.of(),
                    metadata,
                    exception
            );
        }
    }

    private boolean envelopeMetadataLooksValid(JsonNode root) {
        return root.path("eventId").isTextual()
                && root.path("correlationId").isTextual()
                && root.path("occurredAt").isTextual();
    }

    private List<String> missingEnvelopeFields(JsonNode root) {
        List<String> missingFields = new ArrayList<>();
        for (String field : REQUIRED_ENVELOPE_FIELDS) {
            JsonNode value = root.get(field);
            if (value == null || value.isNull() || (value.isTextual() && value.textValue().isBlank())) {
                missingFields.add(field);
            }
        }
        return missingFields;
    }

    private String textValue(JsonNode root, String field) {
        JsonNode value = root.get(field);
        return value != null && value.isTextual() ? value.textValue() : null;
    }

    private boolean nullableInteger(JsonNode value) {
        return value != null && (value.isNull() || value.canConvertToInt());
    }

    private boolean nullableText(JsonNode value) {
        return value != null && (value.isNull() || value.isTextual());
    }

    private MessageDecodingException failure(
            MessageDecodeFailure classification,
            String destination,
            String declaredType,
            String declaredVersion,
            List<String> missingFields,
            BodyMetadata metadata,
            Throwable cause
    ) {
        return new MessageDecodingException(
                classification,
                destination,
                declaredType,
                declaredVersion,
                missingFields,
                metadata.length(),
                metadata.hash(),
                cause
        );
    }

    private record BodyMetadata(int length, String hash) {
        static BodyMetadata from(String body) {
            byte[] bytes = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
            try {
                byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
                return new BodyMetadata(bytes.length, HexFormat.of().formatHex(digest, 0, 8));
            } catch (NoSuchAlgorithmException impossible) {
                throw new IllegalStateException("SHA-256 is unavailable.", impossible);
            }
        }
    }
}
