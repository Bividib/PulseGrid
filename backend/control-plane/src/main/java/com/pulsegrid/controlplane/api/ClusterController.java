package com.pulsegrid.controlplane.api;

import com.pulsegrid.controlplane.cluster.ClusterQueryService;
import com.pulsegrid.controlplane.cluster.ClusterView;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/clusters")
public class ClusterController {
    private final ClusterQueryService clusterQueryService;

    public ClusterController(ClusterQueryService clusterQueryService) {
        this.clusterQueryService = clusterQueryService;
    }

    @GetMapping
    public List<ClusterView> list() {
        return clusterQueryService.list();
    }
}
