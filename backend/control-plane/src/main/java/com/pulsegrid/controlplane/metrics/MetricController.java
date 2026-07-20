package com.pulsegrid.controlplane.metrics;
import org.springframework.web.bind.annotation.*;
import java.time.Instant;import java.util.UUID;
@RestController public class MetricController {private final MetricSampleService metrics;public MetricController(MetricSampleService metrics){this.metrics=metrics;}@GetMapping("/api/administration/metrics") public MetricSampleService.Series range(@RequestParam String scopeType,@RequestParam UUID scopeId,@RequestParam String metric,@RequestParam Instant from,@RequestParam Instant to,@RequestParam(defaultValue="60") int resolutionSeconds,@RequestParam(defaultValue="500") int maxPoints){return metrics.range(scopeType,scopeId,metric,from,to,resolutionSeconds,maxPoints);}}
