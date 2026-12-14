package com.pulsegrid.controlplane.observability;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class BrokerStatusController {
    private final BrokerStatusService service;

    public BrokerStatusController(BrokerStatusService service) {
        this.service = service;
    }

    @GetMapping("/api/administration/broker-status")
    public BrokerStatusService.BrokerStatusSnapshot status(@RequestParam(defaultValue = "false") boolean refresh) {
        return service.status(refresh);
    }
}
