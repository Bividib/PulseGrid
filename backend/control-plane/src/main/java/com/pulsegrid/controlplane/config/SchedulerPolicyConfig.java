package com.pulsegrid.controlplane.config;

import com.pulsegrid.controlplane.cluster.placement.BestFitWorkerPolicy;
import com.pulsegrid.controlplane.cluster.placement.LeastLoadedWorkerPolicy;
import com.pulsegrid.controlplane.cluster.placement.LocalPlacementPolicy;
import com.pulsegrid.controlplane.cluster.placement.SpreadWorkerPolicy;
import com.pulsegrid.controlplane.scheduler.policy.BestFitClusterPolicy;
import com.pulsegrid.controlplane.scheduler.policy.FifoJobSelectionPolicy;
import com.pulsegrid.controlplane.scheduler.policy.GlobalClusterSelectionPolicy;
import com.pulsegrid.controlplane.scheduler.policy.GlobalJobSelectionPolicy;
import com.pulsegrid.controlplane.scheduler.policy.LeastSlackJobSelectionPolicy;
import com.pulsegrid.controlplane.scheduler.policy.PriorityAgingJobSelectionPolicy;
import com.pulsegrid.controlplane.scheduler.policy.ShortestJobFirstPolicy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
public class SchedulerPolicyConfig {
    @Bean
    GlobalJobSelectionPolicy jobPolicy(
            @Value("${pulsegrid.scheduler.job-policy:fifo}") String id,
            @Value("${pulsegrid.scheduler.priority-aging-interval-seconds:300}") long agingIntervalSeconds
    ) {
        if (agingIntervalSeconds <= 0) {
            throw new IllegalArgumentException("Priority aging interval must be positive.");
        }
        return switch (id) {
            case "fifo" -> new FifoJobSelectionPolicy();
            case "priority-aging" -> new PriorityAgingJobSelectionPolicy(Clock.systemUTC(), agingIntervalSeconds);
            case "shortest-job-first" -> new ShortestJobFirstPolicy();
            case "least-slack" -> new LeastSlackJobSelectionPolicy();
            default -> throw new IllegalArgumentException("Unknown job policy: " + id);
        };
    }

    @Bean
    GlobalClusterSelectionPolicy clusterPolicy(
            @Value("${pulsegrid.scheduler.cluster-policy:best-fit}") String id
    ) {
        if (!id.equals("best-fit")) {
            throw new IllegalArgumentException("Unknown cluster policy: " + id);
        }
        return new BestFitClusterPolicy();
    }

    @Bean
    LocalPlacementPolicy localPolicy(
            @Value("${pulsegrid.scheduler.local-policy:least-loaded}") String id
    ) {
        return switch (id) {
            case "least-loaded" -> new LeastLoadedWorkerPolicy();
            case "best-fit" -> new BestFitWorkerPolicy();
            case "spread" -> new SpreadWorkerPolicy();
            default -> throw new IllegalArgumentException("Unknown local policy: " + id);
        };
    }
}
