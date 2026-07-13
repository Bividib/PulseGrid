package com.pulsegrid.controlplane.projection;

import org.springframework.stereotype.Component;

import java.lang.reflect.Array;
import java.time.temporal.TemporalAccessor;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
public class PublicPayloadSanitizer {
    private static final int MAX_DEPTH = 3;
    private static final int MAX_ENTRIES = 32;
    private static final int MAX_LIST_ITEMS = 20;
    private static final int MAX_TEXT_LENGTH = 500;
    private static final Set<String> ALLOWED_KEYS = Set.of(
            "attemptNumber", "attemptStatus", "clusterName", "region", "workerName", "exitCode",
            "retryCount", "maxRetries", "nextRetryAt", "status", "jobStatus", "elapsedSeconds",
            "timeoutSeconds", "scheduledFor", "deadlineAt", "result", "outcome", "details"
    );

    public Map<String, Object> sanitize(Map<String, Object> payload) {
        if (payload == null || payload.isEmpty()) return Map.of();
        Map<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : payload.entrySet()) {
            if (result.size() >= MAX_ENTRIES) break;
            if (!ALLOWED_KEYS.contains(entry.getKey())) continue;
            Object sanitized = sanitizeValue(entry.getValue(), 1);
            if (sanitized != null) result.put(entry.getKey(), sanitized);
        }
        return Map.copyOf(result);
    }

    public String failureSummary(String status, Integer exitCode) {
        return switch (status == null ? "" : status) {
            case "TIMED_OUT" -> "Execution exceeded its timeout.";
            case "DEAD_LETTER" -> "Execution exhausted its retry allowance.";
            case "FAILED" -> exitCode == null
                    ? "Execution did not complete successfully."
                    : "Execution exited with code " + exitCode + ".";
            default -> null;
        };
    }

    private Object sanitizeValue(Object value, int depth) {
        if (value == null || depth > MAX_DEPTH) return null;
        if (value instanceof String text) return text.substring(0, Math.min(text.length(), MAX_TEXT_LENGTH));
        if (value instanceof Number || value instanceof Boolean) return value;
        if (value instanceof Enum<?> || value instanceof TemporalAccessor) return value.toString();
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> nested = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (nested.size() >= MAX_ENTRIES) break;
                if (!(entry.getKey() instanceof String key) || !ALLOWED_KEYS.contains(key)) continue;
                Object sanitized = sanitizeValue(entry.getValue(), depth + 1);
                if (sanitized != null) nested.put(key, sanitized);
            }
            return Map.copyOf(nested);
        }
        if (value instanceof Iterable<?> iterable) {
            List<Object> items = new ArrayList<>();
            for (Object item : iterable) {
                if (items.size() >= MAX_LIST_ITEMS) break;
                Object sanitized = sanitizeValue(item, depth + 1);
                if (sanitized != null) items.add(sanitized);
            }
            return List.copyOf(items);
        }
        if (value.getClass().isArray()) {
            List<Object> items = new ArrayList<>();
            for (int index = 0; index < Math.min(Array.getLength(value), MAX_LIST_ITEMS); index++) {
                Object sanitized = sanitizeValue(Array.get(value, index), depth + 1);
                if (sanitized != null) items.add(sanitized);
            }
            return List.copyOf(items);
        }
        return null;
    }
}
