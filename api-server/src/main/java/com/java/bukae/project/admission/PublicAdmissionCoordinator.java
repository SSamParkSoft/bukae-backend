package com.java.bukae.project.admission;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

@Component
public class PublicAdmissionCoordinator {
    private final ObjectMapper mapper;
    private final TransactionTemplate attempt;
    private final AccountLifecycleFence fence;
    private final long retryBudgetNanos, followerWaitNanos, initialBackoffMillis;
    private final ConcurrentHashMap<Key, CompletableFuture<Object>> inFlight = new ConcurrentHashMap<>();

    @Autowired
    public PublicAdmissionCoordinator(ObjectMapper mapper, PlatformTransactionManager manager, AccountLifecycleFence fence) {
        this(mapper, manager, fence, Duration.ofSeconds(5), Duration.ofSeconds(30), Duration.ofMillis(100));
    }

    PublicAdmissionCoordinator(ObjectMapper mapper, PlatformTransactionManager manager, AccountLifecycleFence fence,
                               Duration retryBudget, Duration followerWait, Duration initialBackoff) {
        this.mapper = mapper.copy().setSerializationInclusion(com.fasterxml.jackson.annotation.JsonInclude.Include.ALWAYS);
        this.attempt = new TransactionTemplate(manager);
        this.fence = fence;
        this.retryBudgetNanos = retryBudget.toNanos();
        this.followerWaitNanos = followerWait.toNanos();
        this.initialBackoffMillis = initialBackoff.toMillis();
    }

    @Transactional(propagation = Propagation.NEVER)
    public <T> T admit(UUID userId, String operation, String idempotencyKey, Object body, Supplier<T> admission) {
        // Also enforce the boundary for direct calls, outside the Spring proxy.
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalTransactionStateException("Public admission requires no ambient transaction");
        }
        Key key = new Key(userId, operation, idempotencyKey, hash(body));
        CompletableFuture<Object> winner = new CompletableFuture<>();
        CompletableFuture<Object> existing = inFlight.putIfAbsent(key, winner);
        if (existing != null) return await(existing);
        try {
            T result = execute(userId, admission);
            // TransactionTemplate has returned only after commit and completion callbacks.
            winner.complete(result);
            return result;
        } catch (RuntimeException | Error failure) {
            winner.completeExceptionally(failure);
            throw failure;
        } finally {
            inFlight.remove(key, winner);
        }
    }

    private <T> T execute(UUID userId, Supplier<T> admission) {
        long started = System.nanoTime();
        long backoffMillis = initialBackoffMillis;
        for (;;) {
            // Returning busy rolls back and releases the connection before any wait/retry.
            Attempt<T> result = attempt.execute(status -> {
                if (!fence.tryLock(userId)) {
                    status.setRollbackOnly();
                    return new Attempt<>(false, null);
                }
                return new Attempt<>(true, admission.get());
            });
            if (result.acquired()) return result.value();
            long remaining = retryBudgetNanos - (System.nanoTime() - started);
            if (remaining <= 0) throw new PublicAdmissionBusyException();
            try {
                TimeUnit.NANOSECONDS.sleep(Math.min(remaining, TimeUnit.MILLISECONDS.toNanos(backoffMillis)));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new PublicAdmissionBusyException();
            }
            if (System.nanoTime() - started >= retryBudgetNanos) throw new PublicAdmissionBusyException();
            backoffMillis = Math.min(500, backoffMillis * 2);
        }
    }

    @SuppressWarnings("unchecked")
    private <T> T await(CompletableFuture<Object> winner) {
        try {
            return (T) winner.get(followerWaitNanos, TimeUnit.NANOSECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new PublicAdmissionBusyException();
        } catch (TimeoutException timeout) {
            throw new PublicAdmissionBusyException();
        } catch (ExecutionException failed) {
            if (failed.getCause() instanceof RuntimeException runtime) throw runtime;
            if (failed.getCause() instanceof Error error) throw error;
            throw new IllegalStateException(failed.getCause());
        }
    }

    private String hash(Object body) {
        try {
            // Typed request serialization covers every field and preserves list order.
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(mapper.writeValueAsBytes(body)));
        } catch (JsonProcessingException | NoSuchAlgorithmException failure) {
            throw new IllegalStateException("Cannot identify admission request", failure);
        }
    }

    private record Key(UUID userId, String operation, String idempotencyKey, String bodyHash) { }
    private record Attempt<T>(boolean acquired, T value) { }
}
