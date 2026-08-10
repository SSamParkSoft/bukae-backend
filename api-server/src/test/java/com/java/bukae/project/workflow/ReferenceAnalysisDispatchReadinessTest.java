package com.java.bukae.project.workflow;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ReferenceAnalysisDispatchReadinessTest {

    @Test
    void masterGateFalseCannotActivateLatch() {
        TemporalWorkflowProperties properties = new TemporalWorkflowProperties();
        properties.setDispatchEnabled(false);
        ReferenceAnalysisDispatchReadiness readiness = new ReferenceAnalysisDispatchReadiness(properties);

        readiness.activate("test");

        assertThat(readiness.isDispatchEnabled()).isFalse();
        assertThat(readiness.snapshot().code()).isEqualTo("DISPATCH_MASTER_GATE_DISABLED");
    }

    @Test
    void latchCanOpenOnlyAfterExplicitActivation() {
        TemporalWorkflowProperties properties = new TemporalWorkflowProperties();
        properties.setDispatchEnabled(true);
        ReferenceAnalysisDispatchReadiness readiness = new ReferenceAnalysisDispatchReadiness(properties);

        assertThat(readiness.isDispatchEnabled()).isFalse();
        readiness.activate("test");

        assertThat(readiness.isDispatchEnabled()).isTrue();
        assertThat(readiness.snapshot().code()).isEqualTo("TEMPORAL_DISPATCH_READY");
    }

    @Test
    void blockingAfterActivationClosesDispatchAndRecordsReason() {
        TemporalWorkflowProperties properties = new TemporalWorkflowProperties();
        properties.setDispatchEnabled(true);
        ReferenceAnalysisDispatchReadiness readiness = new ReferenceAnalysisDispatchReadiness(properties);

        readiness.activate("TEMPORAL_DISPATCH_READY");
        readiness.block("AI_POLLER_NOT_READY");

        assertThat(readiness.isDispatchEnabled()).isFalse();
        assertThat(readiness.snapshot().code()).isEqualTo("AI_POLLER_NOT_READY");
        assertThat(readiness.snapshot().latch()).isFalse();
    }
}
