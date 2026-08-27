package com.java.bukae.project.workflow;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Process-local safety latch for reference dispatch. The master switch is
 * configuration controlled, while the latch opens only after runtime probes
 * confirm the Temporal frontend and all required pollers.
 */
@Component
public class ReferenceAnalysisDispatchReadiness {

    public enum SystemInfoStatus {
        PASS,
        BLOCKED,
        NOT_ATTEMPTED
    }

    public enum ObservationStatus {
        PASS,
        QUERY_ERROR,
        NOT_ATTEMPTED
    }

    private final boolean masterGate;
    private final boolean referenceV2Gate;
    private final AtomicBoolean latch = new AtomicBoolean(false);
    private volatile Snapshot snapshot = Snapshot.blocked("TEMPORAL_NOT_READY", false);

    public ReferenceAnalysisDispatchReadiness(TemporalWorkflowProperties properties) {
        this.masterGate = properties.isDispatchEnabled();
        this.referenceV2Gate = properties.isReferenceV2Enabled();
    }

    public boolean isDispatchEnabled() {
        return masterGate && referenceV2Gate && latch.get();
    }

    public boolean isMasterGateEnabled() {
        return masterGate;
    }

    public boolean isReferenceV2GateEnabled() {
        return referenceV2Gate;
    }

    public Snapshot snapshot() {
        return snapshot;
    }

    public void activate(String code) {
        activate("TEMPORAL_DISPATCH_READY", false, SystemInfoStatus.NOT_ATTEMPTED, List.of());
    }

    public void activate(
            String code,
            boolean backendWorkerStarted,
            SystemInfoStatus temporalGetSystemInfo,
            List<QueueObservation> queueObservations
    ) {
        activate(code, backendWorkerStarted, temporalGetSystemInfo, queueObservations, Instant.now());
    }

    public void activate(
            String code,
            boolean backendWorkerStarted,
            SystemInfoStatus temporalGetSystemInfo,
            List<QueueObservation> queueObservations,
            Instant observedAt
    ) {
        if (!masterGate) {
            snapshot = Snapshot.blocked(
                    "DISPATCH_MASTER_GATE_DISABLED",
                    masterGate,
                    referenceV2Gate,
                    backendWorkerStarted,
                    temporalGetSystemInfo,
                    queueObservations,
                    observedAt
            );
            return;
        }
        if (!referenceV2Gate) {
            snapshot = Snapshot.blocked(
                    "REFERENCE_V2_GATE_DISABLED",
                    masterGate,
                    referenceV2Gate,
                    backendWorkerStarted,
                    temporalGetSystemInfo,
                    queueObservations,
                    observedAt
            );
            return;
        }
        latch.set(true);
        snapshot = new Snapshot(
                code,
                true,
                true,
                true,
                observedAt,
                backendWorkerStarted,
                temporalGetSystemInfo,
                queueObservations
        );
    }

    public void block(String code) {
        block(code, false, SystemInfoStatus.NOT_ATTEMPTED, List.of());
    }

    public void block(
            String code,
            boolean backendWorkerStarted,
            SystemInfoStatus temporalGetSystemInfo,
            List<QueueObservation> queueObservations
    ) {
        block(code, backendWorkerStarted, temporalGetSystemInfo, queueObservations, Instant.now());
    }

    public void block(
            String code,
            boolean backendWorkerStarted,
            SystemInfoStatus temporalGetSystemInfo,
            List<QueueObservation> queueObservations,
            Instant observedAt
    ) {
        latch.set(false);
        snapshot = new Snapshot(
                code,
                masterGate,
                referenceV2Gate,
                false,
                observedAt,
                backendWorkerStarted,
                temporalGetSystemInfo,
                queueObservations
        );
    }

    public record Snapshot(
            String code,
            boolean masterGate,
            boolean referenceV2Gate,
            boolean latch,
            Instant observedAt,
            boolean backendWorkerStarted,
            SystemInfoStatus temporalGetSystemInfo,
            List<QueueObservation> queueObservations
    ) {
        public Snapshot {
            queueObservations = queueObservations == null ? List.of() : List.copyOf(queueObservations);
        }

        static Snapshot blocked(String code, boolean masterGate) {
            return blocked(code, masterGate, false, false, SystemInfoStatus.NOT_ATTEMPTED, List.of(), Instant.now());
        }

        static Snapshot blocked(String code, boolean masterGate, boolean referenceV2Gate) {
            return blocked(code, masterGate, referenceV2Gate, false, SystemInfoStatus.NOT_ATTEMPTED, List.of(), Instant.now());
        }

        static Snapshot blocked(
                String code,
                boolean masterGate,
                boolean referenceV2Gate,
                boolean backendWorkerStarted,
                SystemInfoStatus temporalGetSystemInfo,
                List<QueueObservation> queueObservations,
                Instant observedAt
        ) {
            return new Snapshot(
                    code,
                    masterGate,
                    referenceV2Gate,
                    false,
                    observedAt,
                    backendWorkerStarted,
                    temporalGetSystemInfo,
                    queueObservations
            );
        }
    }

    public record QueueObservation(
            String queueName,
            String queueType,
            String owner,
            boolean readinessRequired,
            ObservationStatus observationStatus,
            boolean pollerSeen,
            boolean fresh,
            Instant latestLastAccessAt,
            Instant cutoffAt
    ) {
    }
}
