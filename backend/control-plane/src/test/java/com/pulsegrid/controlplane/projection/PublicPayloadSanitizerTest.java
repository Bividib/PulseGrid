package com.pulsegrid.controlplane.projection;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PublicPayloadSanitizerTest {
    private final PublicPayloadSanitizer sanitizer = new PublicPayloadSanitizer();

    @Test
    void recursivelyDropsSecretsPathsInternalIdsAndUnknownFields() {
        Map<String, Object> sanitized = sanitizer.sanitize(Map.of(
                "workerName", "worker-eu-a",
                "failureReason", "password=do-not-leak",
                "details", Map.of(
                        "status", "FAILED",
                        "token", "do-not-leak",
                        "details", List.of(Map.of("region", "eu", "credential", "do-not-leak"))
                )
        ));

        assertThat(sanitized).containsEntry("workerName", "worker-eu-a");
        assertThat(sanitized.toString()).doesNotContain("do-not-leak", "failureReason", "token", "credential");
        assertThat(sanitized.toString()).contains("FAILED", "eu");
    }

    @Test
    void boundsLongText() {
        Map<String, Object> sanitized = sanitizer.sanitize(Map.of("workerName", "x".repeat(1000)));

        assertThat((String) sanitized.get("workerName")).hasSize(500);
    }

    @Test
    void replacesDurableFailureTextWithStableUserFacingSummaries() {
        String internal = "Authorization: Bearer secret-token at C:\\private\\worker.log";

        assertThat(sanitizer.failureSummary("FAILED", 17))
                .isEqualTo("Execution exited with code 17.")
                .doesNotContain(internal);
        assertThat(sanitizer.failureSummary("TIMED_OUT", null))
                .isEqualTo("Execution exceeded its timeout.");
        assertThat(sanitizer.failureSummary("DEAD_LETTER", null))
                .isEqualTo("Execution exhausted its retry allowance.");
        assertThat(sanitizer.failureSummary("RUNNING", null)).isNull();
    }
}
