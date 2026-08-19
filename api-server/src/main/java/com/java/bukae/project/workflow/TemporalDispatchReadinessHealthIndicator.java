package com.java.bukae.project.workflow;

import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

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
                .withDetail("backendWorkerStarted", state.backendWorkerStarted())
                .withDetail("temporalGetSystemInfo", state.temporalGetSystemInfo().name())
                .withDetail("queues", state.queueObservations().stream()
                        .map(TemporalDispatchReadinessHealthIndicator::queueDetails)
                        .toList())
                .build();
    }

    private static Map<String, Object> queueDetails(ReferenceAnalysisDispatchReadiness.QueueObservation observation) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("queueName", observation.queueName());
        details.put("queueType", observation.queueType());
        details.put("owner", observation.owner());
        details.put("readinessRequired", observation.readinessRequired());
        details.put("observationStatus", observation.observationStatus().name());
        details.put("pollerSeen", observation.pollerSeen());
        details.put("fresh", observation.fresh());
        details.put(
                "latestLastAccessAt",
                observation.latestLastAccessAt() == null ? null : observation.latestLastAccessAt().toString()
        );
        details.put("cutoffAt", observation.cutoffAt().toString());
        return details;
    }
}
