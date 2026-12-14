package com.pulsegrid.controlplane.api;

import com.pulsegrid.controlplane.cluster.ClusterReader;
import com.pulsegrid.controlplane.cluster.ClusterView;
import com.pulsegrid.controlplane.cluster.ClusterQueueService;
import com.pulsegrid.controlplane.cluster.ClusterPerformanceService;
import com.pulsegrid.controlplane.cluster.configuration.ClusterConfigurationService;
import com.pulsegrid.controlplane.cluster.configuration.ConfigurationActivityService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import com.pulsegrid.controlplane.auth.PulseGridPrincipal;
import com.pulsegrid.controlplane.cluster.registry.WorkerRegistry;
import com.pulsegrid.controlplane.cluster.registry.WorkerView;
import com.pulsegrid.controlplane.jobs.*;
import java.util.UUID;

import java.util.List;

@RestController
@RequestMapping("/api/clusters")
public class ClusterController {
    private final ClusterReader clusterReader;
    private final WorkerRegistry workers;
    private final JobSubmissionService jobs;
    private final ClusterQueueService queue;
    private final ClusterPerformanceService performance;
    private final ClusterConfigurationService configuration;
    private final ConfigurationActivityService configurationActivity;

    public ClusterController(ClusterReader clusterReader, WorkerRegistry workers, JobSubmissionService jobs,
                             ClusterQueueService queue, ClusterPerformanceService performance,
                             ClusterConfigurationService configuration,
                             ConfigurationActivityService configurationActivity) {
        this.clusterReader = clusterReader;
        this.workers=workers; this.jobs=jobs; this.queue=queue; this.performance=performance;
        this.configuration=configuration;
        this.configurationActivity=configurationActivity;
    }

    @GetMapping("/{clusterId}") public ClusterView get(@PathVariable UUID clusterId){ return clusterReader.get(clusterId); }
    @GetMapping("/{clusterId}/workers") public List<WorkerView> workers(@PathVariable UUID clusterId){ clusterReader.get(clusterId); return workers.listForCluster(clusterId); }
    @GetMapping("/{clusterId}/jobs") public JobPage jobs(@AuthenticationPrincipal PulseGridPrincipal p,@PathVariable UUID clusterId,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue="0") int page,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue="10") int size){
        clusterReader.get(clusterId);
        return jobs.listForCluster(p.userId(), clusterId,
                new JobListQuery(null,List.of(),null,null,null,null,null,null,page,size,"createdAt,desc")); }
    @GetMapping("/{clusterId}/queue")
    public ClusterQueueService.QueuePage queue(@AuthenticationPrincipal PulseGridPrincipal principal,
            @PathVariable UUID clusterId,
            @org.springframework.web.bind.annotation.RequestParam(required=false) String q,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue="all") String priority,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue="all") String resources,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue="all") String jobType,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue="oldest") String sort,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue="0") int page,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue="10") int size) {
        return queue.list(principal.userId(), clusterReader.get(clusterId), q, priority, resources, jobType, sort, page, size);
    }
    @GetMapping("/{clusterId}/performance")
    public ClusterPerformanceService.Performance performance(@PathVariable UUID clusterId,
            @org.springframework.web.bind.annotation.RequestParam java.time.Instant from,
            @org.springframework.web.bind.annotation.RequestParam java.time.Instant to,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue="average_wait_time") String metric) {
        clusterReader.get(clusterId);
        return performance.performance(clusterId, from, to, metric);
    }

    @GetMapping("/{clusterId}/configuration")
    public ClusterConfigurationService.Configuration configuration(@PathVariable UUID clusterId) {
        clusterReader.get(clusterId);
        return configuration.get(clusterId);
    }

    @GetMapping("/{clusterId}/configuration/activity")
    public ConfigurationActivityService.ActivityPage configurationActivity(
            @PathVariable UUID clusterId,
            @org.springframework.web.bind.annotation.RequestParam(required=false) String q,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue="0") int page,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue="10") int size) {
        clusterReader.get(clusterId);
        return configurationActivity.forCluster(clusterId, q, page, size);
    }

    @PatchMapping("/{clusterId}/configuration")
    public ClusterConfigurationService.Configuration updateConfiguration(
            @AuthenticationPrincipal PulseGridPrincipal principal, @PathVariable UUID clusterId,
            @RequestBody ClusterConfigurationService.UpdateCluster request) {
        return configuration.updateMetadata(principal.userId(), clusterId, request);
    }

    @PostMapping("/{clusterId}/workers")
    public ClusterConfigurationService.Configuration addWorker(
            @AuthenticationPrincipal PulseGridPrincipal principal, @PathVariable UUID clusterId,
            @RequestBody ClusterConfigurationService.AddWorker request) {
        return configuration.addWorker(principal.userId(), clusterId, request);
    }

    @PatchMapping("/{clusterId}/workers/{workerId}/routing")
    public ClusterConfigurationService.Configuration setWorkerRouting(
            @AuthenticationPrincipal PulseGridPrincipal principal, @PathVariable UUID clusterId,
            @PathVariable UUID workerId, @RequestBody RoutingRequest request) {
        return configuration.setRouting(principal.userId(), clusterId, workerId, request.enabled());
    }

    @DeleteMapping("/{clusterId}/workers/{workerId}")
    public ClusterConfigurationService.Configuration removeWorker(
            @AuthenticationPrincipal PulseGridPrincipal principal, @PathVariable UUID clusterId,
            @PathVariable UUID workerId) {
        return configuration.removeWorker(principal.userId(), clusterId, workerId);
    }

    @GetMapping
    public List<ClusterView> list() {
        return clusterReader.list();
    }

    public record RoutingRequest(boolean enabled) {}
}
