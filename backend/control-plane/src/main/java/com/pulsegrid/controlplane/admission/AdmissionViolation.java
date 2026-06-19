package com.pulsegrid.controlplane.admission;

public record AdmissionViolation(
        String field,
        String code,
        String message
) {
}
