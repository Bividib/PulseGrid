package com.pulsegrid.controlplane.config;
import com.pulsegrid.controlplane.cluster.placement.LocalPlacementPolicy;
import com.pulsegrid.controlplane.scheduler.policy.*;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import java.time.Clock;
@Configuration public class SchedulerPolicyConfig {
 @Bean RuntimeSchedulerPolicyService runtimeSchedulerPolicies(NamedParameterJdbcTemplate jdbc,Clock clock){return new RuntimeSchedulerPolicyService(jdbc,clock);}
}
