package com.java.bukae.project.workflow;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TemporalDispatchReadinessHealthIndicatorTest {

    @Test
    void closedLatchReportsCapabilityOutOfServiceWithoutLeakingTarget() {
        TemporalWorkflowProperties properties = new TemporalWorkflowProperties();
        properties.setDispatchEnabled(true);
        properties.setReferenceV2Enabled(true);
        ReferenceAnalysisDispatchReadiness readiness = new ReferenceAnalysisDispatchReadiness(properties);

        var health = new TemporalDispatchReadinessHealthIndicator(readiness).health();

        assertThat(health.getStatus().getCode()).isEqualTo("OUT_OF_SERVICE");
        assertThat(health.getDetails()).containsEntry("latch", false);
        assertThat(health.getDetails()).doesNotContainKey("target");
    }

    @Test
    void activatedLatchReportsCapabilityUp() {
        TemporalWorkflowProperties properties = new TemporalWorkflowProperties();
        properties.setDispatchEnabled(true);
        properties.setReferenceV2Enabled(true);
        ReferenceAnalysisDispatchReadiness readiness = new ReferenceAnalysisDispatchReadiness(properties);
        readiness.activate("TEMPORAL_DISPATCH_READY");

        var health = new TemporalDispatchReadinessHealthIndicator(readiness).health();

        assertThat(health.getStatus().getCode()).isEqualTo("UP");
        assertThat(health.getDetails()).containsEntry("code", "TEMPORAL_DISPATCH_READY");
    }
}
