package com.pulsegrid.controlplane.api;

import com.pulsegrid.controlplane.cluster.registry.WorkerRegistry;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Collection;

@RestController
@RequestMapping("/api/workers")
public class WorkerController {
    private final WorkerRegistry workerRegistry;

    public WorkerController(WorkerRegistry workerRegistry) {
        this.workerRegistry = workerRegistry;
    }

    @GetMapping
    public Collection<WorkerRegistry.WorkerSnapshot> list() {
        return workerRegistry.list();
    }
}

