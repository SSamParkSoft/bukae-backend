package com.java.bukae.user.repository.account;

import com.java.bukae.user.entity.account.AccountWithdrawalCleanup;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface AccountWithdrawalCleanupRepository extends JpaRepository<AccountWithdrawalCleanup, UUID> {

    Optional<AccountWithdrawalCleanup> findByUserId(UUID userId);

    @Query(value = """
            SELECT user_id
              FROM account_withdrawal_cleanups
             WHERE ((status IN ('PENDING', 'RETRYABLE_FAILED') AND next_attempt_at <= :now)
                 OR (status = 'PROCESSING' AND processing_started_at < :staleBefore))
             ORDER BY next_attempt_at, cleanup_id
             LIMIT 20
            """, nativeQuery = true)
    List<UUID> findDueUserIds(@Param("now") Instant now, @Param("staleBefore") Instant staleBefore);

    @Query(value = """
            SELECT *
              FROM account_withdrawal_cleanups
             WHERE user_id = :userId
               AND ((status IN ('PENDING', 'RETRYABLE_FAILED') AND next_attempt_at <= :now)
                 OR (status = 'PROCESSING' AND processing_started_at < :staleBefore))
             ORDER BY next_attempt_at, cleanup_id
             LIMIT 1
             FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    Optional<AccountWithdrawalCleanup> findDueForUserForUpdateSkipLocked(
            @Param("userId") UUID userId,
            @Param("now") Instant now,
            @Param("staleBefore") Instant staleBefore
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select cleanup from AccountWithdrawalCleanup cleanup where cleanup.cleanupId = :cleanupId")
    Optional<AccountWithdrawalCleanup> findByIdForUpdate(@Param("cleanupId") UUID cleanupId);
}
