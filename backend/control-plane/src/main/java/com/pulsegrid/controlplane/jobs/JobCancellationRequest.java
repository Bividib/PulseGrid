package com.pulsegrid.controlplane.jobs;

public record JobCancellationRequest(String reason) {
    public String normalizedReason() {
        return reason == null || reason.isBlank() ? "User requested cancellation." : reason.trim();
    }
}
