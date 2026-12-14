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
import com.pulsegrid.controlplane.jobs.JobPage;
import com.pulsegrid.controlplane.jobs.JobListQuery;
import com.pulsegrid.controlplane.jobs.JobSubmissionResult;
import com.pulsegrid.controlplane.jobs.JobSubmissionService;
import com.pulsegrid.controlplane.jobs.TagSuggestions;
import jakarta.validation.Valid;
import com.pulsegrid.controlplane.auth.PulseGridPrincipal;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.validation.annotation.Validated;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import java.nio.file.Files;

@RestController
@RequestMapping("/api/jobs")
@Validated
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
    public JobSubmissionResult submit(@AuthenticationPrincipal PulseGridPrincipal principal, @Valid @RequestBody JobSubmissionRequest request) {
        return jobSubmissionService.submit(principal.userId(), request);
    }

    @GetMapping
    public JobPage list(@AuthenticationPrincipal PulseGridPrincipal principal,
            @RequestParam(required=false) String q, @RequestParam(required=false, name="status") List<String> statuses,
            @RequestParam(required=false) String region, @RequestParam(required=false) UUID workerId,
            @RequestParam(required=false) String workerName,
            @RequestParam(required=false) Integer priority,
            @RequestParam(required=false) java.time.Instant createdFrom, @RequestParam(required=false) java.time.Instant createdTo,
            @RequestParam(defaultValue="0") int page, @RequestParam(defaultValue="25") int size,
            @RequestParam(defaultValue="createdAt,desc") String sort) {
        return jobSubmissionService.list(principal.userId(), new JobListQuery(q,statuses,region,workerId,workerName,priority,createdFrom,createdTo,page,size,sort));
    }

    @GetMapping("/{jobId}")
    public JobDetail detail(@AuthenticationPrincipal PulseGridPrincipal principal, @PathVariable UUID jobId) {
        return jobSubmissionService.get(principal.userId(), jobId);
    }

    @GetMapping("/tag-suggestions")
    public TagSuggestions tagSuggestions(
            @AuthenticationPrincipal PulseGridPrincipal principal,
            @RequestParam(defaultValue = "") String query,
            @RequestParam(defaultValue = "30") @Min(1) @Max(100) int limit
    ) {
        if (query.length() > 80) throw new IllegalArgumentException("Tag suggestion query is too long.");
        return jobSubmissionService.tagSuggestions(principal.userId(), query, limit);
    }

    @GetMapping("/{jobId}/attempts")
    public List<JobAttemptView> attempts(@AuthenticationPrincipal PulseGridPrincipal principal, @PathVariable UUID jobId) {
        jobSubmissionService.get(principal.userId(), jobId);
        return jobRuntimeReader.listAttempts(principal.userId(), jobId);
    }

    @GetMapping("/{jobId}/events")
    public List<JobEventView> events(@AuthenticationPrincipal PulseGridPrincipal principal, @PathVariable UUID jobId) {
        jobSubmissionService.get(principal.userId(), jobId);
        return jobRuntimeReader.listEvents(principal.userId(), jobId);
    }

    @GetMapping("/{jobId}/attempts/{attemptId}/logs/{stream}")
    public JobLogTail logs(
            @AuthenticationPrincipal PulseGridPrincipal principal,
            @PathVariable UUID jobId,
            @PathVariable UUID attemptId,
            @PathVariable String stream,
            @RequestParam(defaultValue = "80") int maxLines
    ) {
        jobSubmissionService.get(principal.userId(), jobId);
        return jobRuntimeReader.tailLog(principal.userId(), jobId, attemptId, stream, maxLines);
    }

    @GetMapping("/{jobId}/attempts/{attemptId}/logs/{stream}/download")
    public ResponseEntity<StreamingResponseBody> downloadLog(@AuthenticationPrincipal PulseGridPrincipal principal,
            @PathVariable UUID jobId,@PathVariable UUID attemptId,@PathVariable String stream) {
        jobSubmissionService.get(principal.userId(),jobId);
        var download=jobRuntimeReader.downloadLog(principal.userId(),jobId,attemptId,stream);
        String filename="pulsegrid-"+jobId.toString().substring(0,8)+"-"+attemptId.toString().substring(0,8)+"-"+download.stream()+".log";
        StreamingResponseBody body=output->{try(var input=Files.newInputStream(download.path())){byte[] buffer=new byte[8192];long remaining=download.bytes();while(remaining>0){int read=input.read(buffer,0,(int)Math.min(buffer.length,remaining));if(read<0)break;output.write(buffer,0,read);remaining-=read;}}};
        return ResponseEntity.ok().contentType(MediaType.TEXT_PLAIN).contentLength(download.bytes())
                .header("Content-Disposition","attachment; filename=\""+filename+"\"")
                .header("X-PulseGrid-Truncated",Boolean.toString(download.truncated())).body(body);
    }

    @PostMapping("/{jobId}/cancel")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public JobCancellationResult cancel(
            @AuthenticationPrincipal PulseGridPrincipal principal,
            @PathVariable UUID jobId,
            @RequestBody(required = false) JobCancellationRequest request
    ) {
        return jobCancellationService.cancel(principal.userId(), jobId, request);
    }
}

