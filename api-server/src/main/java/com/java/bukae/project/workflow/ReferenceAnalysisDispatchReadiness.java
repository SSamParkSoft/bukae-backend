package com.java.bukae.project.workflow;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Process-local safety latch for reference dispatch. The master switch is
 * configuration controlled, while the latch opens only after runtime probes
 * confirm the Temporal frontend and all required pollers.
 */
@Component
public class ReferenceAnalysisDispatchReadiness {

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
        if (!masterGate) {
            snapshot = Snapshot.blocked("DISPATCH_MASTER_GATE_DISABLED", masterGate);
            return;
        }
        if (!referenceV2Gate) {
            snapshot = Snapshot.blocked("REFERENCE_V2_GATE_DISABLED", masterGate, referenceV2Gate);
            return;
        }
        if (latch.compareAndSet(false, true)) {
            snapshot = new Snapshot("TEMPORAL_DISPATCH_READY", true, true, true, Instant.now());
        }
    }

    public void block(String code) {
        latch.set(false);
        snapshot = new Snapshot(code, masterGate, referenceV2Gate, false, Instant.now());
    }

    public record Snapshot(String code, boolean masterGate, boolean referenceV2Gate, boolean latch, Instant observedAt) {
        static Snapshot blocked(String code, boolean masterGate) {
            return new Snapshot(code, masterGate, false, false, Instant.now());
        }

        static Snapshot blocked(String code, boolean masterGate, boolean referenceV2Gate) {
            return new Snapshot(code, masterGate, referenceV2Gate, false, Instant.now());
        }
    }
}
