package com.pulsegrid.controlplane.api;

import com.pulsegrid.controlplane.jobs.JobDetail;
import com.pulsegrid.controlplane.jobs.JobAttemptView;
import com.pulsegrid.controlplane.jobs.JobCancellationRequest;
import com.pulsegrid.controlplane.jobs.JobCancellationResult;
import com.pulsegrid.controlplane.jobs.JobCancellationService;
import com.pulsegrid.controlplane.jobs.JobEventView;
import com.pulsegrid.controlplane.jobs.JobLogTail;
import com.pulsegrid.controlplane.jobs.JobRuntimeReader;
import com.pulsegrid.controlplane.jobs.JobSummary;
import com.pulsegrid.controlplane.jobs.JobSubmissionResult;
import com.pulsegrid.controlplane.jobs.JobSubmissionService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/jobs")
public class JobController {
    private final JobSubmissionService jobSubmissionService;
    private final JobCancellationService jobCancellationService;
    private final JobRuntimeReader jobRuntimeReader;

    public JobController(
            JobSubmissionService jobSubmissionService,
            JobCancellationService jobCancellationService,
            JobRuntimeReader jobRuntimeReader
    ) {
        this.jobSubmissionService = jobSubmissionService;
        this.jobCancellationService = jobCancellationService;
        this.jobRuntimeReader = jobRuntimeReader;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public JobSubmissionResult submit(@Valid @RequestBody JobSubmissionRequest request) {
        return jobSubmissionService.submit(request);
    }

    @GetMapping
    public List<JobSummary> list() {
        return jobSubmissionService.listRecent();
    }

    @GetMapping("/{jobId}")
    public JobDetail detail(@PathVariable UUID jobId) {
        return jobSubmissionService.get(jobId);
    }

    @GetMapping("/{jobId}/attempts")
    public List<JobAttemptView> attempts(@PathVariable UUID jobId) {
        return jobRuntimeReader.listAttempts(jobId);
    }

    @GetMapping("/{jobId}/events")
    public List<JobEventView> events(@PathVariable UUID jobId) {
        return jobRuntimeReader.listEvents(jobId);
    }

    @GetMapping("/{jobId}/attempts/{attemptId}/logs/{stream}")
    public JobLogTail logs(
            @PathVariable UUID jobId,
            @PathVariable UUID attemptId,
            @PathVariable String stream,
            @RequestParam(defaultValue = "80") int maxLines
    ) {
        return jobRuntimeReader.tailLog(jobId, attemptId, stream, maxLines);
    }

    @PostMapping("/{jobId}/cancel")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public JobCancellationResult cancel(
            @PathVariable UUID jobId,
            @RequestBody(required = false) JobCancellationRequest request
    ) {
        return jobCancellationService.cancel(jobId, request);
    }
}

