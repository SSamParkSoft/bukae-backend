package com.java.bukae.security.authstate;

import io.lettuce.core.ScanArgs;
import io.lettuce.core.ScanCursor;
import io.lettuce.core.ScriptOutputType;
import io.lettuce.core.api.sync.RedisCommands;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/** Redis holds only fenced projections, never authority or bearer credentials. */
public final class RedisAuthStateStore implements AuthStateStore {
    static final String PREFIX = "bukae:auth:state:";
    private static final String READ = script("read.lua");
    private static final String BEGIN = script("begin.lua");
    private static final String PUBLISH = script("publish.lua");
    private static final Set<String> STATUSES = Set.of("ACTIVE", "BANNED", "WITHDRAWN", "NOT_FOUND");
    private final Supplier<RedisCommands<String, String>> commands;
    private final long readyTtlMillis;
    private ScanCursor cursor = ScanCursor.INITIAL;
    private final ArrayDeque<String> scanPage = new ArrayDeque<>();

    public RedisAuthStateStore(RedisCommands<String, String> commands, Duration readyTtl) {
        this(() -> commands, readyTtl);
    }

    public RedisAuthStateStore(Supplier<RedisCommands<String, String>> commands, Duration readyTtl) {
        if (readyTtl.isNegative() || readyTtl.isZero()) throw new IllegalArgumentException("Positive TTL required");
        this.commands = commands;
        this.readyTtlMillis = Math.max(1, readyTtl.toMillis());
    }

    @Override
    public Snapshot read(UUID userId) {
        return available(() -> {
            List<String> result = commands.get().eval(READ, ScriptOutputType.MULTI, new String[]{key(userId)});
            Phase phase = Phase.valueOf(result.get(0));
            if (phase != Phase.READY) return new Snapshot(phase, null, null);
            String status = result.get(1);
            if (!STATUSES.contains(status)) throw new IllegalStateException("Invalid auth status");
            return new Snapshot(phase, status, result.get(2).isEmpty() ? null : Instant.parse(result.get(2)));
        });
    }

    @Override
    public Guard begin(UUID userId) {
        return available(() -> {
            String nonce = UUID.randomUUID().toString();
            String generation = commands.get().eval(BEGIN, ScriptOutputType.VALUE, new String[]{key(userId)}, nonce);
            return new Guard(generation, nonce);
        });
    }

    @Override
    public boolean publish(UUID userId, Guard guard, String status, Instant revokedAt) {
        if (!STATUSES.contains(status)) throw new IllegalArgumentException("Unsupported auth status");
        return available(() -> {
            Long result = commands.get().eval(PUBLISH, ScriptOutputType.INTEGER, new String[]{key(userId)},
                    guard.generation(), guard.token(), status, revokedAt == null ? "" : revokedAt.toString(),
                    Long.toString(readyTtlMillis));
            return result == 1;
        });
    }

    @Override
    public synchronized List<UUID> pendingUsers(int limit) {
        if (limit < 1 || limit > 1000) throw new IllegalArgumentException("Scan limit must be 1..1000");
        return available(() -> {
            // One cursor page and at most limit state reads per tick; never materialize the keyspace.
            if (scanPage.isEmpty()) {
                var page = commands.get().scan(cursor, ScanArgs.Builder.matches(PREFIX + "*").limit(limit));
                cursor = page.isFinished() ? ScanCursor.INITIAL : ScanCursor.of(page.getCursor());
                // COUNT is a Redis hint, not a hard limit. Retain excess page keys so none starve.
                scanPage.addAll(page.getKeys());
            }
            List<UUID> users = new ArrayList<>();
            for (int checked = 0; checked < limit && !scanPage.isEmpty(); checked++) {
                String key = scanPage.removeFirst();
                UUID userId = UUID.fromString(key.substring(PREFIX.length()));
                if (read(userId).phase() == Phase.CHANGING) users.add(userId);
            }
            return List.copyOf(users);
        });
    }

    private static String key(UUID userId) { return PREFIX + userId; }

    private static <T> T available(Supplier<T> action) {
        try {
            return action.get();
        } catch (AuthStateUnavailableException e) {
            throw e;
        } catch (RuntimeException e) {
            // Public classification stays credential-free; callers must not fall back to the database.
            throw new AuthStateUnavailableException("Authentication state unavailable", e);
        }
    }

    private static String script(String name) {
        try {
            return new ClassPathResource("authstate/" + name).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }
}
