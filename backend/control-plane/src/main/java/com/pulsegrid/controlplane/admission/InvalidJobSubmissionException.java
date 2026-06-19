package com.pulsegrid.controlplane.admission;

import java.util.List;

public class InvalidJobSubmissionException extends RuntimeException {
    private final List<AdmissionViolation> violations;

    public InvalidJobSubmissionException(List<AdmissionViolation> violations) {
        super("Job submission failed admission checks");
        this.violations = List.copyOf(violations);
    }

    public List<AdmissionViolation> violations() {
        return violations;
    }
}
