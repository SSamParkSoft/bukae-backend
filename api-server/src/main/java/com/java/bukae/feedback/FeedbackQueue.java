package com.java.bukae.feedback;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.lettuce.core.Consumer;
import io.lettuce.core.Limit;
import io.lettuce.core.Range;
import io.lettuce.core.RedisCommandExecutionException;
import io.lettuce.core.ScriptOutputType;
import io.lettuce.core.SetArgs;
import io.lettuce.core.StreamMessage;
import io.lettuce.core.XAutoClaimArgs;
import io.lettuce.core.XGroupCreateArgs;
import io.lettuce.core.XReadArgs;
import io.lettuce.core.api.sync.RedisCommands;
import io.lettuce.core.codec.StringCodec;
import io.lettuce.core.output.IntegerListOutput;
import io.lettuce.core.protocol.CommandArgs;
import io.lettuce.core.protocol.ProtocolKeyword;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/** Owns the Redis boundary for durable admission and at-least-once delivery. */
public final class FeedbackQueue {
    private static final String PREFIX = "bukae:feedback:v1:";
    static final String STREAM = PREFIX + "queue";
    static final String GROUP = "persist";
    static final String QUARANTINE = PREFIX + "quarantine";
    private static final String PENDING = PREFIX + "pending";
    private static final String COMPLETED = PREFIX + "completed";
    private static final String COMPLETED_AGE = PREFIX + "completed-age";
    private static final String BARRIER = PREFIX + "barrier";
    private static final String LEASE = PREFIX + "lease";
    private static final String MAX_PENDING = "512";
    private static final String MAX_COMPLETED = "4096";
    private static final int MAX_QUARANTINED = 64;
    private static final int MAX_PAYLOAD_BYTES = 4096;
    private static final String MEMORY_WATERMARK = Long.toString(48L * 1024 * 1024);
    private static final String COMPLETED_TTL = Long.toString(Duration.ofDays(7).toMillis());
    private static final Duration LEASE_TTL = Duration.ofSeconds(60);
    private static final String ACCEPT = script("accept.lua");
    private static final String FINISH = script("finish.lua");
    private static final String UPDATE_LEASE = script("lease.lua");
    private static final String PURGE = script("purge.lua");

    private final Supplier<RedisCommands<String, String>> commands;
    private final ObjectMapper json;

    public FeedbackQueue(Supplier<RedisCommands<String, String>> commands, ObjectMapper json) {
        this.commands = commands;
        this.json = json;
    }

    /** Returns only after local AOF confirms the accepted write, including exact retries. */
    public void accept(FeedbackEntry entry) {
        long result;
        try {
            byte[] payload = json.writeValueAsBytes(entry);
            if (payload.length > MAX_PAYLOAD_BYTES) throw unavailable();
            String receipt = receiptKey(entry);
            String fingerprint = fingerprint(entry);
            // Use the same non-reconnecting connection for both commands. A new connection
            // after a transient disconnect cannot confirm this request's earlier write offset.
            var redis = commands.get();
            result = redis.eval(ACCEPT, ScriptOutputType.INTEGER,
                    new String[]{STREAM, PENDING, COMPLETED, BARRIER}, receipt, fingerprint,
                    new String(payload, StandardCharsets.UTF_8), MEMORY_WATERMARK, MAX_PENDING,
                    entry.userId().toString());
            if (result == 1 && !confirmAof(redis)) result = 0;
        } catch (JsonProcessingException | RuntimeException ignored) {
            throw unavailable();
        }
        if (result == -1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Feedback request key already used");
        }
        if (result != 1) throw unavailable();
    }

    boolean hasWork() {
        return commands.get().xlen(STREAM) > 0;
    }

    boolean hasQuarantine() {
        return commands.get().xlen(QUARANTINE) > 0;
    }

    Map<String, UUID> quarantinedOwners() {
        var owners = new LinkedHashMap<String, UUID>();
        for (var message : commands.get().xrange(QUARANTINE, Range.unbounded(), Limit.from(MAX_QUARANTINED))) {
            var owner = message.getBody().get("owner");
            if (owner == null) continue;
            try {
                // The server stamps this field outside the submitted payload.
                owners.put(message.getId(), UUID.fromString(owner));
            } catch (IllegalArgumentException ignored) {
                // Entries without a usable owner need operator adjudication.
            }
        }
        return owners;
    }

    boolean purgeQuarantine(String token, List<String> ids) {
        var redis = commands.get();
        var args = new String[1 + ids.size()];
        args[0] = token;
        for (int i = 0; i < ids.size(); i++) {
            args[i + 1] = ids.get(i);
        }
        long count = redis.eval(PURGE, ScriptOutputType.INTEGER, new String[]{QUARANTINE, LEASE}, args);
        return count >= 0 && (count == 0 || confirmAof(redis));
    }

    String tryLease() {
        String token = UUID.randomUUID().toString();
        return "OK".equals(commands.get().set(LEASE, token, SetArgs.Builder.nx().px(LEASE_TTL))) ? token : null;
    }

    boolean renewLease(String token) {
        return updateLease(token, LEASE_TTL.toMillis());
    }

    void releaseLease(String token) {
        updateLease(token, 0);
    }

    private boolean updateLease(String token, long ttl) {
        return 1L == commands.get().<Long>eval(UPDATE_LEASE, ScriptOutputType.INTEGER,
                new String[]{LEASE}, token, Long.toString(ttl));
    }

    StreamMessage<String, String> read(Duration claimIdle, String consumerName) {
        var redis = commands.get();
        try {
            return read(redis, claimIdle, consumerName);
        } catch (RedisCommandExecutionException failure) {
            if (failure.getMessage() == null || !failure.getMessage().startsWith("NOGROUP")) throw failure;
            try {
                redis.xgroupCreate(XReadArgs.StreamOffset.from(STREAM, "0-0"), GROUP, XGroupCreateArgs.Builder.mkstream());
            } catch (RedisCommandExecutionException existing) {
                if (existing.getMessage() == null || !existing.getMessage().startsWith("BUSYGROUP")) throw existing;
            }
            return read(redis, claimIdle, consumerName);
        }
    }

    private StreamMessage<String, String> read(RedisCommands<String, String> redis, Duration claimIdle, String consumerName) {
        var consumer = Consumer.from(GROUP, consumerName);
        var claimed = redis.xautoclaim(STREAM, XAutoClaimArgs.Builder.xautoclaim(consumer, claimIdle, "0-0").count(1));
        if (!claimed.getMessages().isEmpty()) return claimed.getMessages().getFirst();
        var ready = redis.xreadgroup(consumer, XReadArgs.Builder.count(1), XReadArgs.StreamOffset.lastConsumed(STREAM));
        return ready.isEmpty() ? null : ready.getFirst();
    }

    FeedbackEntry decode(StreamMessage<String, String> message) throws JsonProcessingException {
        String payload = message.getBody().get("payload");
        if (payload == null) throw new IllegalArgumentException("Missing feedback payload");
        FeedbackEntry entry = json.readValue(payload, FeedbackEntry.class);
        if (entry == null || entry.userId() == null || entry.requestKey() == null || entry.acceptedAt() == null
                || !entry.userId().toString().equals(message.getBody().get("owner"))
                || !receiptKey(entry).equals(message.getBody().get("receipt"))) {
            throw new IllegalArgumentException("Invalid feedback payload");
        }
        var request = new FeedbackRequest(entry.category(), entry.areas(), entry.message(), entry.sourcePage());
        if (!request.equals(request.normalized())) {
            throw new IllegalArgumentException("Non-canonical feedback payload");
        }
        return entry;
    }

    enum Disposition { FINISHED, DEFERRED, QUARANTINE_FULL }

    Disposition finish(String token, String id, String reason) {
        var redis = commands.get();
        long result = redis.eval(FINISH, ScriptOutputType.INTEGER,
                new String[]{STREAM, PENDING, COMPLETED, COMPLETED_AGE, QUARANTINE, LEASE},
                token, GROUP, id, reason, Integer.toString(MAX_QUARANTINED), MAX_COMPLETED, COMPLETED_TTL);
        if (result == -1) return Disposition.QUARANTINE_FULL;
        if (result == 1 && (reason.isEmpty() || confirmAof(redis))) return Disposition.FINISHED;
        return Disposition.DEFERRED;
    }

    private static boolean confirmAof(RedisCommands<String, String> redis) {
        List<Long> counts = redis.dispatch(AofCommand.WAITAOF, new IntegerListOutput<>(StringCodec.UTF8),
                new CommandArgs<>(StringCodec.UTF8).add(1).add(0).add(200));
        return counts.size() == 2 && counts.getFirst() == 1;
    }

    private static String receiptKey(FeedbackEntry entry) {
        return hash((entry.userId() + ":" + entry.requestKey()).getBytes(StandardCharsets.UTF_8));
    }

    private String fingerprint(FeedbackEntry entry) throws JsonProcessingException {
        return hash(json.writeValueAsBytes(new Content(entry.category(), entry.areas(), entry.message(), entry.sourcePage())));
    }

    private record Content(String category, List<String> areas, String message, String sourcePage) {}

    private static String hash(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 unavailable", exception);
        }
    }

    private static String script(String name) {
        try {
            return new ClassPathResource("feedback/" + name).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Feedback queue unavailable");
    }

    private enum AofCommand implements ProtocolKeyword {
        WAITAOF;

        private final byte[] bytes = name().getBytes(StandardCharsets.US_ASCII);

        @Override
        public byte[] getBytes() {
            return bytes;
        }
    }
}
