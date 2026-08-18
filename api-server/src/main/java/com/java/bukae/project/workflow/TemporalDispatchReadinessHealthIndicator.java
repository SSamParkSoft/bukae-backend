package com.java.bukae.project.workflow;

import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

/** Machine-readable, target-redacted readiness state for deployment checks. */
@Component("temporalDispatchReadiness")
public class TemporalDispatchReadinessHealthIndicator implements HealthIndicator {

    private final ReferenceAnalysisDispatchReadiness readiness;

    public TemporalDispatchReadinessHealthIndicator(ReferenceAnalysisDispatchReadiness readiness) {
        this.readiness = readiness;
    }

    @Override
    public Health health() {
        ReferenceAnalysisDispatchReadiness.Snapshot state = readiness.snapshot();
        Health.Builder builder = state.latch()
                ? Health.up()
                : Health.outOfService();
        return builder
                .withDetail("code", state.code())
                .withDetail("masterGate", state.masterGate())
                .withDetail("referenceV2Gate", state.referenceV2Gate())
                .withDetail("latch", state.latch())
                .withDetail("observedAt", state.observedAt().toString())
                .build();
    }
}
