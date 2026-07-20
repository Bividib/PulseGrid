package com.pulsegrid.controlplane.operator;

import com.pulsegrid.controlplane.auth.PulseGridPrincipal;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
public class OperatorController {
    private final OperatorOperationService operations;
    private final com.pulsegrid.controlplane.scheduler.policy.RuntimeSchedulerPolicyService policies;
    private final WorkerRestartOperationService workerRestarts;
    public OperatorController(OperatorOperationService operations, com.pulsegrid.controlplane.scheduler.policy.RuntimeSchedulerPolicyService policies,WorkerRestartOperationService workerRestarts) { this.operations = operations;this.policies=policies;this.workerRestarts=workerRestarts; }

    @PostMapping("/api/clusters/{clusterId}/drain")
    public OperatorOperation drain(@AuthenticationPrincipal PulseGridPrincipal principal, @PathVariable UUID clusterId) {
        return operations.drainCluster(principal.userId(), clusterId);
    }
    @PostMapping("/api/clusters/{clusterId}/resume")
    public OperatorOperation resume(@AuthenticationPrincipal PulseGridPrincipal principal, @PathVariable UUID clusterId) {
        return operations.resumeCluster(principal.userId(), clusterId);
    }
    @GetMapping("/api/administration/operations/{operationId}")
    public OperatorOperation operation(@AuthenticationPrincipal PulseGridPrincipal principal, @PathVariable UUID operationId) {
        return operations.get(operationId);
    }
    @GetMapping("/api/administration/scheduler-policies") public com.pulsegrid.controlplane.scheduler.policy.RuntimeSchedulerPolicyService.Config policies(){return policies.get();}
    @PutMapping("/api/administration/scheduler-policies") public com.pulsegrid.controlplane.scheduler.policy.RuntimeSchedulerPolicyService.Config policies(@AuthenticationPrincipal PulseGridPrincipal principal,@RequestBody PolicyUpdate value){return policies.update(principal.userId(),value.revision(),value.jobPolicy(),value.clusterPolicy(),value.localPolicy());}
    public record PolicyUpdate(long revision,String jobPolicy,String clusterPolicy,String localPolicy){}
    @PostMapping("/api/workers/{workerId}/restart") public OperatorOperation restart(@AuthenticationPrincipal PulseGridPrincipal principal,@PathVariable UUID workerId){return workerRestarts.restart(principal.userId(),workerId);}
}
