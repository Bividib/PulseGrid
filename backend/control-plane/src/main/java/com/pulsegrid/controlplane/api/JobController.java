package com.pulsegrid.controlplane.api;

import com.pulsegrid.controlplane.jobs.JobDetail;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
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
    public List<JobSummary> list() {
        return jobSubmissionService.listRecent();
    }

    @GetMapping("/{jobId}")
    public JobDetail detail(@PathVariable UUID jobId) {
        return jobSubmissionService.get(jobId);
    }
}

