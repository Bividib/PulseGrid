package com.pulsegrid.controlplane.api;

import java.util.Map;

public record ApiErrorResponse(
        String error,
        String message,
        Map<String, String> fields
) {
}
