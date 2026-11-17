package com.java.bukae.security.authstate;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Shared cache contract; database snapshots may only be published through a current guard. */
public interface AuthStateStore {
    enum Phase { MISSING, CHANGING, READY }

    record Snapshot(Phase phase, String status, Instant revokedAt) {}

    record Guard(String generation, String token) {}

    Snapshot read(UUID userId);

    Guard begin(UUID userId);

    boolean publish(UUID userId, Guard guard, String status, Instant revokedAt);

    /** Returns a bounded scan page of current-generation pending users. */
    List<UUID> pendingUsers(int limit);
}
