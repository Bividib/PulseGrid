package com.pulsegrid.controlplane.api;

import com.pulsegrid.controlplane.cluster.ClusterReader;
import com.pulsegrid.controlplane.cluster.ClusterView;
import org.springframework.web.bind.annotation.GetMapping;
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

    public ClusterController(ClusterReader clusterReader, WorkerRegistry workers, JobSubmissionService jobs) {
        this.clusterReader = clusterReader;
        this.workers=workers; this.jobs=jobs;
    }

    @GetMapping("/{clusterId}") public ClusterView get(@PathVariable UUID clusterId){ return clusterReader.get(clusterId); }
    @GetMapping("/{clusterId}/workers") public List<WorkerView> workers(@PathVariable UUID clusterId){ clusterReader.get(clusterId); return workers.listForCluster(clusterId); }
    @GetMapping("/{clusterId}/jobs") public JobPage jobs(@AuthenticationPrincipal PulseGridPrincipal p,@PathVariable UUID clusterId,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue="0") int page,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue="10") int size){
        clusterReader.get(clusterId);
        return jobs.listForCluster(p.userId(), clusterId,
                new JobListQuery(null,List.of(),null,null,null,null,page,size,"createdAt,desc")); }

    @GetMapping
    public List<ClusterView> list() {
        return clusterReader.list();
    }
}
