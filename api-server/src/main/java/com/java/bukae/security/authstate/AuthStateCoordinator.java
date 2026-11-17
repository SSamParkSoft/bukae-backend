package com.java.bukae.security.authstate;

import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;
import java.util.concurrent.Semaphore;

/** Coordinates fresh account projections and Redis publication under the account fence. */
@Component
public class AuthStateCoordinator {
    private final boolean enabled;
    private final AuthStateStore store;
    private final UserRepository users;
    private final AccountLifecycleFence fence;
    private final TransactionTemplate fresh;
    private final Semaphore loads;
    private final ThreadPoolTaskScheduler recoveryScheduler = new ThreadPoolTaskScheduler();
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(AuthStateCoordinator.class);
    @Value("${app.auth-state.reconcile-delay-ms:1000}")
    private long reconcileDelayMillis = 1000;

    @jakarta.annotation.PostConstruct
    void startRecovery() {
        if (!enabled) return;
        recoveryScheduler.setPoolSize(1);
        recoveryScheduler.setThreadNamePrefix("auth-state-recovery-");
        recoveryScheduler.initialize();
        recoveryScheduler.scheduleWithFixedDelay(this::reconcilePending,
                java.time.Duration.ofMillis(Math.max(100, reconcileDelayMillis)));
    }

    @jakarta.annotation.PreDestroy
    void stopRecovery() { recoveryScheduler.shutdown(); }

    public AuthStateCoordinator(@Value("${app.auth-state.enabled:false}") boolean enabled,
            ObjectProvider<AuthStateStore> stores, UserRepository users, AccountLifecycleFence fence,
            PlatformTransactionManager transactions,
            @Value("${app.auth-state.max-concurrent-loads:4}") int maxLoads) {
        this.enabled = enabled;
        this.store = stores.getIfAvailable();
        this.users = users;
        this.fence = fence;
        this.loads = new Semaphore(Math.max(1, maxLoads));
        this.fresh = new TransactionTemplate(transactions);
        fresh.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        fresh.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        fresh.setTimeout(3);
        if (enabled && store == null) throw new IllegalStateException("Auth state store is required");
    }

    public boolean enabled() { return enabled; }

    public AuthStateStore.Snapshot read(UUID userId) {
        try {
            var state = store.read(userId);
            if (state.phase() == AuthStateStore.Phase.READY) return state;
            if (state.phase() == AuthStateStore.Phase.CHANGING) throw unavailable();
            return load(userId, false);
        } catch (AuthStateUnavailableException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new AuthStateUnavailableException("Account access verification unavailable", exception);
        }
    }

    /** Called after blocker checks, while the caller owns the account mutation fence. */
    public void preBlock(UUID userId) {
        if (!enabled) return;
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Auth state pre-block requires account transaction");
        }
        // Do not publish from completion callbacks: the old connection may still be held.
        // Persistent CHANGING is the retry record for commit, rollback and process death.
        fence.lock(userId);
        store.begin(userId);
    }

    private AuthStateStore.Snapshot load(UUID userId, boolean reconcile) {
        // Admission precedes transaction creation, so a cold request flood cannot drain JDBC.
        if (!loads.tryAcquire()) throw unavailable();
        try {
            return fresh.execute(transaction -> {
                if (!fence.tryLock(userId)) throw unavailable();
                var current = store.read(userId);
                if (current.phase() == AuthStateStore.Phase.READY) return current;
                if (!reconcile && current.phase() == AuthStateStore.Phase.CHANGING) throw unavailable();
                var projection = users.findAccessState(userId);
                String status = projection.map(value -> value.getStatus().name()).orElse("NOT_FOUND");
                var revokedAt = projection.map(UserRepository.UserAccessState::getAccessRevokedAt).orElse(null);
                var guard = store.begin(userId);
                if (!store.publish(userId, guard, status, revokedAt)) throw unavailable();
                return new AuthStateStore.Snapshot(AuthStateStore.Phase.READY, status, revokedAt);
            });
        } finally {
            loads.release();
        }
    }

    public void reconcilePending() {
        if (!enabled) return;
        int failures = 0;
        try {
            for (UUID userId : store.pendingUsers(16)) {
                try { load(userId, true); }
                catch (RuntimeException ignored) { failures++; }
            }
        } catch (RuntimeException ignored) { failures++; }
        // Aggregate once per tick without user IDs, Redis messages or credentials.
        if (failures > 0) log.warn("Auth state recovery deferred {} operations; pending guards retained", failures);
    }

    private AuthStateUnavailableException unavailable() {
        return new AuthStateUnavailableException("Account access verification unavailable");
    }
}
