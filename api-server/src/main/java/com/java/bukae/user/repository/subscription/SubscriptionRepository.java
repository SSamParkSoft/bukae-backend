package com.java.bukae.user.repository.subscription;

import com.java.bukae.user.entity.subscription.ProductCode;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;
import java.time.LocalDateTime;
import java.util.List;

public interface SubscriptionRepository extends JpaRepository<Subscription, UUID> {
    interface EndingCandidate {
        UUID getSubscriptionId();
        LocalDateTime getEffectiveServiceEndAt();
    }
    interface RefundReviewCandidate {
        UUID getSubscriptionId();
        LocalDateTime getRequestedAt();
    }
    interface RenewalCandidate {
        UUID getSubscriptionId();
        LocalDateTime getEffectiveServiceEndAt();
    }
    boolean existsByUserIdAndStatusIn(UUID userId, Collection<SubscriptionStatus> statuses);
    Optional<Subscription> findTopByUserIdOrderByCreatedAtDesc(UUID userId);
    Optional<Subscription> findTopByUserIdOrderByServiceEndAtDesc(UUID userId);
    Optional<Subscription> findTopByUserIdAndStatusInOrderByServiceEndAtDesc(
            UUID userId, Collection<SubscriptionStatus> statuses);

    boolean existsByUserIdAndProductCodeInAndServiceStartAtLessThanEqualAndServiceEndAtGreaterThan(
            UUID userId,
            Collection<ProductCode> productCodes,
            LocalDateTime at,
            LocalDateTime after
    );

    @Query("SELECT subscription.userId FROM Subscription subscription WHERE subscription.subscriptionId = :subscriptionId")
    Optional<UUID> findUserIdBySubscriptionId(@Param("subscriptionId") UUID subscriptionId);

    @Query(value = """
            SELECT subscription_id AS "subscriptionId",
                   COALESCE(gift_deferred_until, service_end_at) AS "effectiveServiceEndAt"
            FROM subscriptions
            WHERE status = 'ACTIVE'
              AND product_code IN ('PRO_MONTHLY', 'PRO_SIX_MONTH')
              AND COALESCE(gift_deferred_until, service_end_at) <= :now
              AND NOT EXISTS (
                  SELECT 1 FROM billing_renewal_attempts attempt
                  WHERE attempt.source_subscription_id = subscriptions.subscription_id
                    AND attempt.attempt_number = 0
              )
            ORDER BY "effectiveServiceEndAt", subscription_id
            LIMIT :batchSize
            """, nativeQuery = true)
    List<RenewalCandidate> findDueRenewalCandidates(
            @Param("now") LocalDateTime now, @Param("batchSize") int batchSize);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT subscription FROM Subscription subscription WHERE subscription.subscriptionId = :subscriptionId")
    Optional<Subscription> findByIdForUpdate(@Param("subscriptionId") UUID subscriptionId);

    @Query(value = """
            SELECT * FROM subscriptions
            WHERE user_id = :userId
              AND status IN ('ACTIVE', 'CANCEL_SCHEDULED')
            ORDER BY created_at DESC, subscription_id DESC
            LIMIT 1
            FOR UPDATE
            """, nativeQuery = true)
    Optional<Subscription> findLatestCancellableByUserIdForUpdate(@Param("userId") UUID userId);

    @Query(value = """
            SELECT subscription_id AS "subscriptionId",
                   COALESCE(gift_deferred_until, service_end_at) AS "effectiveServiceEndAt"
            FROM subscriptions
            WHERE status = 'CANCEL_SCHEDULED'
              AND gift_deferred_until IS NOT NULL
              AND COALESCE(gift_deferred_until, service_end_at) <= :now
              AND (COALESCE(gift_deferred_until, service_end_at), subscription_id) > (:afterEndAt, :afterSubscriptionId)
            ORDER BY "effectiveServiceEndAt", subscription_id
            LIMIT :batchSize
            """, nativeQuery = true)
    List<EndingCandidate> findGiftEndingCandidatesAfter(
            @Param("now") LocalDateTime now,
            @Param("afterEndAt") LocalDateTime afterEndAt,
            @Param("afterSubscriptionId") UUID afterSubscriptionId,
            @Param("batchSize") int batchSize);

    @Query(value = """
            SELECT subscription_id AS "subscriptionId", refund_requested_at AS "requestedAt"
            FROM subscriptions
            WHERE status = 'REVIEW_REQUIRED'
              AND refund_requested_at IS NOT NULL
              AND (refund_requested_at, subscription_id) > (:afterRequestedAt, :afterSubscriptionId)
            ORDER BY refund_requested_at, subscription_id
            LIMIT :batchSize
            """, nativeQuery = true)
    List<RefundReviewCandidate> findRefundReviewCandidatesAfter(
            @Param("afterRequestedAt") LocalDateTime afterRequestedAt,
            @Param("afterSubscriptionId") UUID afterSubscriptionId,
            @Param("batchSize") int batchSize);
}
