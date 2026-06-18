package com.pulsegrid.controlplane.api;

import com.pulsegrid.common.domain.RegionMode;
import com.pulsegrid.controlplane.jobs.JobSubmissionResult;
import com.pulsegrid.controlplane.jobs.JobSubmissionService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/jobs")
public class JobController {
    private final JobSubmissionService jobSubmissionService;

    public JobController(JobSubmissionService jobSubmissionService) {
        this.jobSubmissionService = jobSubmissionService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public JobSubmissionResult submit(@Valid @RequestBody JobSubmissionRequest request) {
        return jobSubmissionService.submit(request);
    }

    @GetMapping
    public List<Map<String, Object>> list() {
        return jobSubmissionService.listRecent();
    }

    public record JobSubmissionRequest(
            UUID userId,
            @NotBlank String name,
            @NotBlank String image,
            @NotBlank String command,
            Map<String, String> environment,
            String preferredRegion,
            @NotNull RegionMode regionMode,
            @Min(1) int requestedCpu,
            @Min(1) int requestedMemoryMb,
            Integer requestedVramMb,
            int priority,
            @Min(1) int timeoutSeconds,
            @Min(0) int maxRetries,
            Integer estimatedRuntimeSeconds,
            Instant scheduledFor,
            Map<String, String> tags
    ) {
    }
}

