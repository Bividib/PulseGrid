package com.pulsegrid.controlplane.observability;

import com.pulsegrid.controlplane.auth.PulseGridPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/broker")
@Validated
public class BrokerManagementController {
    private final BrokerManagementService service;

    public BrokerManagementController(BrokerManagementService service) { this.service = service; }

    @GetMapping("/queues")
    public BrokerManagementService.QueuePage queues(@RequestParam(defaultValue = "") String q) {
        return service.queues(q);
    }

    @GetMapping("/queues/{queueName:.+}/messages")
    public BrokerManagementService.MessagePage messages(@PathVariable String queueName,
            @RequestParam(defaultValue = "") String q, @RequestParam(defaultValue = "") String type,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size) {
        return service.messages(queueName, q, type, page, size);
    }

    @GetMapping("/queues/{queueName:.+}/messages/detail")
    public BrokerManagementService.BrokerMessage message(@PathVariable String queueName,
            @RequestParam String messageId) {
        return service.message(queueName, messageId);
    }

    @PostMapping("/queues/{queueName:.+}/messages/retry")
    public BrokerManagementService.OperationResult retry(@AuthenticationPrincipal PulseGridPrincipal principal,
            @PathVariable String queueName, @Valid @RequestBody RetryRequest request) {
        return service.retry(principal.userId(), queueName, request.messageId(), request.destinationQueue());
    }

    @DeleteMapping("/queues/{queueName:.+}/messages")
    public BrokerManagementService.OperationResult delete(@AuthenticationPrincipal PulseGridPrincipal principal,
            @PathVariable String queueName, @RequestParam String messageId) {
        return service.delete(principal.userId(), queueName, messageId);
    }

    public record RetryRequest(@NotBlank String messageId, @NotBlank String destinationQueue) {}
}
