package com.pulsegrid.controlplane.api;

import java.util.Map;

public record ApiErrorResponse(
        String code,
        String message,
        Map<String, String> fieldErrors,
        String requestId
) {
    public ApiErrorResponse {
        fieldErrors = fieldErrors == null ? Map.of() : Map.copyOf(fieldErrors);
        requestId = requestId == null ? RequestCorrelation.current() : requestId;
    }

    public ApiErrorResponse(String code, String message, Map<String, String> fieldErrors) {
        this(code, message, fieldErrors, null);
    }
}
