package com.java.bukae.user.repository.billing;

import com.java.bukae.user.entity.billing.BillingRenewalAttempt;
import com.java.bukae.user.entity.billing.BillingRenewalAttemptStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BillingRenewalAttemptRepository extends JpaRepository<BillingRenewalAttempt, UUID> {

    Optional<BillingRenewalAttempt> findByLogicalRenewalKeyAndAttemptNumber(
            String logicalRenewalKey, int attemptNumber);

    boolean existsBySourceSubscriptionIdAndAttemptNumber(UUID sourceSubscriptionId, int attemptNumber);

    @Query("""
            SELECT COUNT(attempt) > 0 FROM BillingRenewalAttempt attempt
            WHERE attempt.status IN :statuses AND attempt.sourceSubscriptionId IN (
                SELECT subscription.subscriptionId FROM Subscription subscription WHERE subscription.userId = :userId
            )
            """)
    boolean existsForUserByStatusIn(
            @Param("userId") UUID userId, @Param("statuses") Collection<BillingRenewalAttemptStatus> statuses);

    Optional<BillingRenewalAttempt> findByProviderOrderId(String providerOrderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT attempt FROM BillingRenewalAttempt attempt WHERE attempt.providerOrderId = :providerOrderId")
    Optional<BillingRenewalAttempt> findByProviderOrderIdForUpdate(@Param("providerOrderId") String providerOrderId);

    @Query("SELECT attempt.sourceSubscriptionId FROM BillingRenewalAttempt attempt "
            + "WHERE attempt.renewalAttemptId = :id")
    Optional<UUID> findSourceSubscriptionIdByRenewalAttemptId(@Param("id") UUID renewalAttemptId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT attempt FROM BillingRenewalAttempt attempt WHERE attempt.renewalAttemptId = :id")
    Optional<BillingRenewalAttempt> findByIdForUpdate(@Param("id") UUID renewalAttemptId);

    @Query(value = """
            SELECT *
            FROM billing_renewal_attempts
            WHERE status = 'PENDING'
              AND COALESCE(retry_at, original_due_at) <= :now
            ORDER BY COALESCE(retry_at, original_due_at), renewal_attempt_id
            LIMIT :batchSize
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<BillingRenewalAttempt> findDueForUpdateSkipLocked(
            @Param("now") LocalDateTime now,
            @Param("batchSize") int batchSize);

    List<BillingRenewalAttempt> findTop50ByStatusAndUpdatedAtBeforeOrderByUpdatedAtAsc(
            BillingRenewalAttemptStatus status, LocalDateTime updatedAt);

    boolean existsBySourceSubscriptionIdAndStatusIn(
            UUID sourceSubscriptionId, java.util.Collection<BillingRenewalAttemptStatus> statuses);

    boolean existsByPaymentMethodIdAndStatusIn(
            UUID paymentMethodId, java.util.Collection<BillingRenewalAttemptStatus> statuses);

    @Query(value = """
            SELECT EXISTS (
                SELECT 1 FROM billing_renewal_attempts
                WHERE source_subscription_id = :subscriptionId
                  AND attempt_number = 1
                  AND status IN ('PENDING', 'PROCESSING')
            )
            """, nativeQuery = true)
    boolean existsGraceRenewalBySourceSubscriptionId(@Param("subscriptionId") UUID subscriptionId);

    long countByStatus(BillingRenewalAttemptStatus status);
}
