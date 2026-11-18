package com.java.bukae.feedback;

import com.fasterxml.jackson.core.JsonProcessingException;
import io.lettuce.core.StreamMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Map;

/** Drains one small sequential batch per tick on an executor dedicated to feedback. */
final class FeedbackWorker implements AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(FeedbackWorker.class);
    private static final int BATCH_SIZE = 4;

    private final FeedbackQueue queue;
    private final FeedbackWriter writer;
    private final Clock clock;
    private final Duration claimIdle;
    private final String consumer;
    private final ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();

    private Instant retryAt = Instant.MIN;
    private long retryDelaySeconds = 1;
    private Instant quarantineAlertAt = Instant.MIN;
    private Instant quarantineSweepAt = Instant.MIN;

    FeedbackWorker(FeedbackQueue queue, FeedbackWriter writer) {
        this(queue, writer, Clock.systemUTC(), Duration.ofSeconds(1));
    }

    FeedbackWorker(FeedbackQueue queue, FeedbackWriter writer, Clock clock, Duration claimIdle) {
        this(queue, writer, clock, claimIdle, "feedback-writer");
    }

    FeedbackWorker(FeedbackQueue queue, FeedbackWriter writer, Clock clock, Duration claimIdle, String consumer) {
        this.queue = queue;
        this.writer = writer;
        this.clock = clock;
        this.claimIdle = claimIdle;
        this.consumer = consumer;
    }

    public void start() {
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("feedback-writer-");
        scheduler.setErrorHandler(error -> log.error("Feedback worker tick failed unexpectedly"));
        scheduler.initialize();
        scheduler.scheduleWithFixedDelay(this::runOnce, Duration.ofMillis(500));
    }

    synchronized void runOnce() {
        if (clock.instant().isBefore(retryAt)) return;
        String lease = null;
        try {
            // Empty polling must not write lease churn to the shared AOF.
            boolean sweep = shouldSweepQuarantine();
            boolean hasWork = queue.hasWork();
            if (!hasWork && !sweep) return;
            lease = queue.tryLease();
            if (lease == null) return;
            if (sweep) sweepQuarantine(lease);
            for (int index = 0; hasWork && index < BATCH_SIZE; index++) {
                if (!queue.renewLease(lease)) break;
                var message = queue.read(claimIdle, consumer);
                if (message == null) break;
                String reason = persist(message);
                var disposition = queue.finish(lease, message.getId(), reason);
                if (disposition == FeedbackQueue.Disposition.QUARANTINE_FULL) {
                    var now = clock.instant();
                    if (!now.isBefore(quarantineAlertAt)) {
                        log.error("Feedback quarantine is full; pending feedback retained");
                        quarantineAlertAt = now.plusSeconds(60);
                    }
                    continue;
                }
                if (disposition != FeedbackQueue.Disposition.FINISHED) {
                    backOff();
                    return;
                }
                if (!reason.isEmpty()) log.error("Feedback entry quarantined; reason={}", reason);
            }
            retryDelaySeconds = 1;
        } catch (RuntimeException ignored) {
            // Redis/client and JDBC errors can contain feedback or credential material.
            log.warn("Feedback processing deferred; backoff={}s", retryDelaySeconds);
            backOff();
        } finally {
            if (lease != null) {
                try {
                    queue.releaseLease(lease);
                } catch (RuntimeException ignored) {
                    // Token expiry recovers a lease if the process or Redis connection is lost.
                    log.warn("Feedback worker lease release deferred");
                }
            }
        }
    }

    private boolean shouldSweepQuarantine() {
        var now = clock.instant();
        if (now.isBefore(quarantineSweepAt)) return false;
        if (queue.hasQuarantine()) return true;
        quarantineSweepAt = now.plusSeconds(60);
        return false;
    }

    private void sweepQuarantine(String lease) {
        try {
            var owners = queue.quarantinedOwners();
            if (!owners.isEmpty()) {
                var removed = writer.withdrawnOrMissing(new HashSet<>(owners.values()));
                var ids = owners.entrySet().stream()
                        .filter(entry -> removed.contains(entry.getValue()))
                        .map(Map.Entry::getKey).toList();
                if (!ids.isEmpty() && !queue.purgeQuarantine(lease, ids)) {
                    throw new IllegalStateException("Quarantine purge deferred");
                }
            }
            quarantineSweepAt = clock.instant().plusSeconds(60);
        } catch (RuntimeException ignored) {
            // An uncertain owner lookup or lease never permits deleting a quarantine payload.
            quarantineSweepAt = clock.instant().plusSeconds(30);
            log.warn("Feedback quarantine privacy cleanup deferred");
        }
    }

    private String persist(StreamMessage<String, String> message) {
        FeedbackEntry entry;
        try {
            entry = queue.decode(message);
        } catch (JsonProcessingException | IllegalArgumentException ignored) {
            return "MALFORMED";
        }
        try {
            // The writer's transaction proxy returns after commit; only then may Redis delete.
            writer.persist(entry);
            return "";
        } catch (FeedbackWriter.PayloadConflictException ignored) {
            return "PAYLOAD_CONFLICT";
        }
    }

    private void backOff() {
        retryAt = clock.instant().plusSeconds(retryDelaySeconds);
        retryDelaySeconds = Math.min(retryDelaySeconds * 2, 30);
    }

    @Override
    public void close() {
        scheduler.shutdown();
    }
}
