package com.pulsegrid.controlplane.admission;

import com.pulsegrid.common.resources.ResourceProfile;
import com.pulsegrid.controlplane.admission.policy.ClusterCapacityAdmissionPolicy;
import com.pulsegrid.controlplane.admission.policy.RegionAdmissionPolicy;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AdmissionPolicyWiringTest {
    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withBean(AdmissionProperties.class, () -> new AdmissionProperties(3600, 3))
            .withBean(ClusterCapacityCatalog.class, () -> () -> List.of(
                    new ClusterCapacity("eu", "HEALTHY", ResourceProfile.of(4, 4096, null))
            ))
            .withUserConfiguration(TestConfiguration.class);

    @Test
    void springDiscoversEveryAdmissionPolicy() {
        contextRunner.run(context -> {
            assertThat(context).hasSingleBean(JobAdmissionController.class);
            assertThat(context).hasSingleBean(SubmissionSafetyLimitsPolicy.class);
            assertThat(context).hasSingleBean(RegionAdmissionPolicy.class);
            assertThat(context).hasSingleBean(ClusterCapacityAdmissionPolicy.class);
        });
    }

    @Configuration(proxyBeanMethods = false)
    @Import({
            JobAdmissionController.class,
            SubmissionSafetyLimitsPolicy.class,
            RegionAdmissionPolicy.class,
            ClusterCapacityAdmissionPolicy.class
    })
    static class TestConfiguration {
    }
}
