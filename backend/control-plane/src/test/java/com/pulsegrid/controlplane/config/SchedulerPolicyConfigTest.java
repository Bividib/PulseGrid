package com.pulsegrid.controlplane.config;
import com.pulsegrid.controlplane.scheduler.policy.RuntimeSchedulerPolicyService;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import java.time.Clock;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
class SchedulerPolicyConfigTest {
 @Test void rejectsUnknownPoliciesInsteadOfFallingBack(){var service=new RuntimeSchedulerPolicyService(mock(NamedParameterJdbcTemplate.class),Clock.systemUTC());assertThatThrownBy(()->service.validate("mystery","best-fit","least-loaded")).isInstanceOf(IllegalArgumentException.class);assertThatThrownBy(()->service.validate("fifo","best-fit","mystery")).isInstanceOf(IllegalArgumentException.class);}
}
