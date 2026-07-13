package com.pulsegrid.controlplane.api;

import com.pulsegrid.controlplane.auth.PulseGridPrincipal;
import com.pulsegrid.controlplane.operational.OperationalQueryService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
public class OperationalQueryController {
    private final OperationalQueryService queries;
    private final Policies policies;

    public OperationalQueryController(OperationalQueryService queries,
            @Value("${pulsegrid.scheduler.job-policy:fifo}") String job,
            @Value("${pulsegrid.scheduler.cluster-policy:best-fit}") String cluster,
            @Value("${pulsegrid.scheduler.local-policy:least-loaded}") String local) {
        this.queries = queries;
        this.policies = new Policies(
                new PolicyGroup(job, List.of("fifo", "priority-aging", "shortest-job-first", "least-slack")),
                new PolicyGroup(cluster, List.of("best-fit")),
                new PolicyGroup(local, List.of("least-loaded", "best-fit", "spread")));
    }

    @GetMapping("/api/search")
    public SearchResults search(@AuthenticationPrincipal PulseGridPrincipal principal,
            @RequestParam String q, @RequestParam(defaultValue = "8") int limit) {
        return queries.search(principal.userId(), q, limit);
    }

    @GetMapping("/api/activity")
    public List<ActivityItem> activity(@AuthenticationPrincipal PulseGridPrincipal principal,
            @RequestParam(defaultValue = "20") int limit) {
        return queries.activity(principal.userId(), limit);
    }

    @GetMapping("/api/scheduler/policies")
    public Policies policies() {
        return policies;
    }

    public record SearchItem(UUID id, String label, String kind) {}
    public record SearchResults(List<SearchItem> jobs, List<SearchItem> clusters, List<SearchItem> workers) {}
    public record ActivityItem(UUID eventId, UUID jobId, UUID attemptId, String eventType, String jobName,
                               Map<String, Object> payload, Instant createdAt) {}
    public record PolicyGroup(String active, List<String> available) {}
    public record Policies(PolicyGroup job, PolicyGroup cluster, PolicyGroup local) {}
}
