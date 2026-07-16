package com.pulsegrid.controlplane.api;

import com.pulsegrid.controlplane.auth.PulseGridPrincipal;
import com.pulsegrid.controlplane.operational.OperationalQueryService;
import com.pulsegrid.controlplane.operational.DashboardSummary;
import com.pulsegrid.controlplane.scheduler.policy.RuntimeSchedulerPolicyService;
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
    private final RuntimeSchedulerPolicyService runtimePolicies;

    public OperationalQueryController(OperationalQueryService queries, RuntimeSchedulerPolicyService runtimePolicies) {
        this.queries = queries;
        this.runtimePolicies = runtimePolicies;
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

    @GetMapping("/api/dashboard/summary")
    public DashboardSummary dashboardSummary(@AuthenticationPrincipal PulseGridPrincipal principal) {
        return queries.dashboardSummary(principal.userId());
    }

    @GetMapping("/api/scheduler/policies")
    public Policies policies() {
        var value=runtimePolicies.get();
        return new Policies(
                new PolicyGroup(value.jobPolicy(), RuntimeSchedulerPolicyService.JOB_POLICIES.stream().sorted().toList()),
                new PolicyGroup(value.clusterPolicy(), RuntimeSchedulerPolicyService.CLUSTER_POLICIES.stream().sorted().toList()),
                new PolicyGroup(value.localPolicy(), RuntimeSchedulerPolicyService.LOCAL_POLICIES.stream().sorted().toList()));
    }

    public record SearchItem(UUID id, String label, String kind) {}
    public record SearchResults(List<SearchItem> jobs, List<SearchItem> clusters, List<SearchItem> workers) {}
    public record ActivityItem(UUID eventId, UUID jobId, UUID attemptId, String eventType, String jobName,
                               Map<String, Object> payload, Instant createdAt) {}
    public record PolicyGroup(String active, List<String> available) {}
    public record Policies(PolicyGroup job, PolicyGroup cluster, PolicyGroup local) {}
}
