package com.pulsegrid.controlplane.admission;

import java.util.List;

public record JobAdmissionResult(
        boolean accepted,
        List<AdmissionViolation> violations
) {
    public JobAdmissionResult {
        violations = List.copyOf(violations);
        accepted = violations.isEmpty();
    }

    public static JobAdmissionResult from(List<AdmissionViolation> violations) {
        return new JobAdmissionResult(violations.isEmpty(), violations);
    }
}
