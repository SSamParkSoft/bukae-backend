package com.java.bukae.user.service.account;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.repository.account.UserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.FlushModeType;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

@Component
public class AccountLifecycleFence {
    private final UserRepository userRepository;

    @PersistenceContext
    private EntityManager entityManager;

    public AccountLifecycleFence(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    public void lock(UUID userId) {
        if (userId == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        boolean transactionScoped = TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.isSynchronizationActive()
                && entityManager.isJoinedToTransaction();
        AcquiredLocks acquired = transactionScoped ? TransactionSynchronizationManager.getSynchronizations().stream()
                .filter(AcquiredLocks.class::isInstance).map(AcquiredLocks.class::cast).findFirst().orElse(null) : null;
        if (acquired != null && acquired.reusable && acquired.userIds.contains(userId)) {
            // JPA native AUTO queries flush pending writes; preserve that visibility when eliding SQL.
            if (entityManager.getFlushMode() == FlushModeType.AUTO) entityManager.flush();
            return;
        }
        entityManager.createNativeQuery(
                        "SELECT pg_advisory_xact_lock(hashtextextended(CAST(:userId AS text), 936))")
                .setParameter("userId", userId)
                .getSingleResult();
        if (transactionScoped) {
            if (acquired == null) {
                acquired = new AcquiredLocks();
                TransactionSynchronizationManager.registerSynchronization(acquired);
            }
            if (acquired.reusable) acquired.userIds.add(userId);
        }
    }

    /** Nonblocking acquisition for a fresh public admission transaction only. */
    public boolean tryLock(UUID userId) {
        if (userId == null) throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive()
                || !entityManager.isJoinedToTransaction()) {
            throw new IllegalStateException("Admission fence requires an active joined transaction");
        }
        AcquiredLocks acquired = TransactionSynchronizationManager.getSynchronizations().stream()
                .filter(AcquiredLocks.class::isInstance).map(AcquiredLocks.class::cast).findFirst().orElse(null);
        if (acquired != null && acquired.reusable && acquired.userIds.contains(userId)) {
            if (entityManager.getFlushMode() == FlushModeType.AUTO) entityManager.flush();
            return true;
        }
        boolean locked = Boolean.TRUE.equals(entityManager.createNativeQuery(
                        "SELECT pg_try_advisory_xact_lock(hashtextextended(CAST(:userId AS text), 936))")
                .setParameter("userId", userId).getSingleResult());
        if (locked) {
            if (acquired == null) {
                acquired = new AcquiredLocks();
                TransactionSynchronizationManager.registerSynchronization(acquired);
            }
            if (acquired.reusable) acquired.userIds.add(userId);
        }
        return locked;
    }

    private static final class AcquiredLocks implements TransactionSynchronization {
        private final Set<UUID> userIds = new HashSet<>();
        private boolean reusable = true;

        @Override public void savepoint(Object savepoint) { userIds.clear(); }
        // Later rollback callbacks may acquire locks before the database rolls back.
        // Those locks can be released by rollback, so do not memoize again in this transaction.
        @Override public void savepointRollback(Object savepoint) { disable(); }
        @Override public void beforeCompletion() { disable(); }
        @Override public void afterCompletion(int status) { disable(); }

        private void disable() { reusable = false; userIds.clear(); }
    }

    public User lockActive(UUID userId) {
        lock(userId);
        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }
        return user;
    }

    /**
     * Serializes account mutations without adding a user row lock after subscription or
     * work-item locks. The advisory fence still coordinates with withdrawal.
     */
    public User requireActiveForAccountMutation(UUID userId) {
        lock(userId);
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }
        return user;
    }
}
