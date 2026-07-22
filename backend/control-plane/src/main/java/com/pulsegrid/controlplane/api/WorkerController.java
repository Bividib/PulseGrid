package com.pulsegrid.controlplane.api;

import com.pulsegrid.controlplane.cluster.registry.WorkerRegistry;
import com.pulsegrid.controlplane.cluster.registry.WorkerView;
import com.pulsegrid.controlplane.cluster.configuration.LocalWorkerProcessService;
import com.pulsegrid.controlplane.auth.PulseGridPrincipal;
import com.pulsegrid.controlplane.worker.WorkerDetailService;
import com.pulsegrid.controlplane.cluster.configuration.ConfigurationActivityService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.PathVariable;
import java.util.UUID;

import java.util.Collection;

@RestController
@RequestMapping("/api/workers")
public class WorkerController {
    private final WorkerRegistry workerRegistry;
    private final WorkerDetailService details;
    private final ConfigurationActivityService configurationActivity;

    public WorkerController(WorkerRegistry workerRegistry, WorkerDetailService details,
                            ConfigurationActivityService configurationActivity) {
        this.workerRegistry = workerRegistry;
        this.details = details;
        this.configurationActivity = configurationActivity;
    }

    @GetMapping
    public Collection<WorkerView> list() {
        return workerRegistry.list();
    }
    @GetMapping("/{workerId}") public WorkerView get(@PathVariable UUID workerId) {
        try { return workerRegistry.view(workerId); }
        catch (IllegalArgumentException ex) { throw new java.util.NoSuchElementException("Worker "+workerId+" was not found."); }
    }

    @GetMapping("/{workerId}/detail")
    public WorkerDetailService.Detail detail(@PathVariable UUID workerId) {
        return details.detail(workerId);
    }

    @GetMapping("/{workerId}/configuration")
    public WorkerDetailService.Configuration configuration(@PathVariable UUID workerId) {
        return details.configuration(workerId);
    }

    @GetMapping("/{workerId}/configuration/activity")
    public ConfigurationActivityService.ActivityPage configurationActivity(
            @PathVariable UUID workerId,
            @RequestParam(required=false) String q,
            @RequestParam(defaultValue="0") int page,
            @RequestParam(defaultValue="10") int size) {
        workerRegistry.view(workerId);
        return configurationActivity.forWorker(workerId, q, page, size);
    }

    @PatchMapping("/{workerId}/configuration")
    public WorkerDetailService.Configuration updateConfiguration(
            @AuthenticationPrincipal PulseGridPrincipal principal,
            @PathVariable UUID workerId,
            @RequestBody WorkerDetailService.Update request) {
        return details.update(principal.userId(), workerId, request);
    }

    @PostMapping("/{workerId}/drain")
    public WorkerDetailService.Configuration drain(@AuthenticationPrincipal PulseGridPrincipal principal,
                                                   @PathVariable UUID workerId) {
        return details.drain(principal.userId(), workerId);
    }

    @PostMapping("/{workerId}/enable")
    public WorkerDetailService.Configuration enable(@AuthenticationPrincipal PulseGridPrincipal principal,
                                                    @PathVariable UUID workerId) {
        return details.enable(principal.userId(), workerId);
    }

    @PostMapping("/{workerId}/start")
    public WorkerDetailService.Configuration start(@AuthenticationPrincipal PulseGridPrincipal principal,
                                                   @PathVariable UUID workerId) {
        return details.start(principal.userId(), workerId);
    }

    @PostMapping("/{workerId}/kill")
    public WorkerDetailService.Configuration kill(@AuthenticationPrincipal PulseGridPrincipal principal,
                                                  @PathVariable UUID workerId) {
        return details.kill(principal.userId(), workerId);
    }

    @GetMapping("/{workerId}/logs")
    public LocalWorkerProcessService.LogTail logs(@PathVariable UUID workerId,
                                                  @RequestParam(defaultValue = "100") int maxLines) {
        return details.logs(workerId, maxLines);
    }
}

