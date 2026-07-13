package com.pulsegrid.controlplane.api;

import com.pulsegrid.controlplane.cluster.registry.WorkerRegistry;
import com.pulsegrid.controlplane.cluster.registry.WorkerView;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.PathVariable;
import java.util.UUID;

import java.util.Collection;

@RestController
@RequestMapping("/api/workers")
public class WorkerController {
    private final WorkerRegistry workerRegistry;

    public WorkerController(WorkerRegistry workerRegistry) {
        this.workerRegistry = workerRegistry;
    }

    @GetMapping
    public Collection<WorkerView> list() {
        return workerRegistry.list();
    }
    @GetMapping("/{workerId}") public WorkerView get(@PathVariable UUID workerId) {
        try { return workerRegistry.view(workerId); }
        catch (IllegalArgumentException ex) { throw new java.util.NoSuchElementException("Worker "+workerId+" was not found."); }
    }
}

