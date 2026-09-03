package com.java.bukae.project.workflow;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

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

    @Test
    void healthDetailsSerializeAllowlistedRuntimeAndQueueEvidence() {
        TemporalWorkflowProperties properties = new TemporalWorkflowProperties();
        properties.setDispatchEnabled(true);
        properties.setReferenceV2Enabled(true);
        ReferenceAnalysisDispatchReadiness readiness = new ReferenceAnalysisDispatchReadiness(properties);
        Instant observedAt = Instant.parse("2026-08-19T04:00:00Z");
        readiness.block(
                "BACKEND_POLLER_NOT_READY",
                true,
                ReferenceAnalysisDispatchReadiness.SystemInfoStatus.PASS,
                List.of(new ReferenceAnalysisDispatchReadiness.QueueObservation(
                        "reference-intelligence-persistence",
                        "ACTIVITY",
                        "BACKEND",
                        true,
                        ReferenceAnalysisDispatchReadiness.ObservationStatus.PASS,
                        true,
                        false,
                        null,
                        observedAt.minusSeconds(30)
                )),
                observedAt
        );

        var health = new TemporalDispatchReadinessHealthIndicator(readiness).health();

        assertThat(health.getDetails()).containsEntry("backendWorkerStarted", true);
        assertThat(health.getDetails()).containsEntry("temporalGetSystemInfo", "PASS");
        assertThat(health.getDetails()).doesNotContainKey("target");
        assertThat(health.getDetails().get("queues")).isInstanceOf(List.class);
        @SuppressWarnings("unchecked")
        var queues = (List<java.util.Map<String, Object>>) health.getDetails().get("queues");
        assertThat(queues).hasSize(1);
        assertThat(queues.get(0)).containsEntry("observationStatus", "PASS");
        assertThat(queues.get(0)).containsEntry("latestLastAccessAt", null);
        assertThat(queues.get(0)).containsEntry("fresh", false);
    }
}
