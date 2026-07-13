package com.pulsegrid.controlplane.api;

import com.pulsegrid.controlplane.cluster.ClusterReader;
import com.pulsegrid.controlplane.cluster.ClusterView;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/clusters")
public class ClusterController {
    private final ClusterReader clusterReader;

    public ClusterController(ClusterReader clusterReader) {
        this.clusterReader = clusterReader;
    }

    @GetMapping
    public List<ClusterView> list() {
        return clusterReader.list();
    }
}
