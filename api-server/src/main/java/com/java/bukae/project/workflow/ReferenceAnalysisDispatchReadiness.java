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
    private final AtomicBoolean latch = new AtomicBoolean(false);
    private volatile Snapshot snapshot = Snapshot.blocked("TEMPORAL_NOT_READY", false);

    public ReferenceAnalysisDispatchReadiness(TemporalWorkflowProperties properties) {
        this.masterGate = properties.isDispatchEnabled();
    }

    public boolean isDispatchEnabled() {
        return masterGate && latch.get();
    }

    public boolean isMasterGateEnabled() {
        return masterGate;
    }

    public Snapshot snapshot() {
        return snapshot;
    }

    public void activate(String code) {
        if (!masterGate) {
            snapshot = Snapshot.blocked("DISPATCH_MASTER_GATE_DISABLED", masterGate);
            return;
        }
        if (latch.compareAndSet(false, true)) {
            snapshot = new Snapshot("TEMPORAL_DISPATCH_READY", true, true, Instant.now());
        }
    }

    public void block(String code) {
        latch.set(false);
        snapshot = new Snapshot(code, masterGate, false, Instant.now());
    }

    public record Snapshot(String code, boolean masterGate, boolean latch, Instant observedAt) {
        static Snapshot blocked(String code, boolean masterGate) {
            return new Snapshot(code, masterGate, false, Instant.now());
        }
    }
}
