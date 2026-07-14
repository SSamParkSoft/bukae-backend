package com.java.bukae.user.repository.subscription;

import com.java.bukae.user.entity.subscription.SubscriptionPeriod;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

import java.util.List;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

public interface SubscriptionPeriodRepository extends JpaRepository<SubscriptionPeriod, UUID> {
    interface UsagePeriodCandidate {
        UUID getSubscriptionId();
        UUID getPeriodId();
    }
    interface DuePeriodCandidate {
        UUID getPeriodId();
        java.time.LocalDateTime getDueAt();
    }
    List<SubscriptionPeriod> findBySubscriptionIdOrderByPeriodIndex(UUID subscriptionId);
    long countBySubscriptionId(UUID subscriptionId);

    @Query(value = """
            SELECT period.subscription_period_id AS "periodId", period.period_start_at AS "dueAt"
            FROM subscription_periods period
            JOIN subscriptions subscription ON subscription.subscription_id = period.subscription_id
            WHERE period.status IN ('SCHEDULED', 'USED')
              AND period.granted_at IS NULL
              AND period.period_start_at <= :now
              AND subscription.status <> 'REFUNDED'
              AND period.period_start_at < subscription.service_end_at
              AND (period.period_start_at, period.subscription_period_id) > (:afterDueAt, :afterPeriodId)
            ORDER BY period.period_start_at, period.subscription_period_id
            LIMIT :batchSize
            """, nativeQuery = true)
    List<DuePeriodCandidate> findDueCandidatesAfter(
            @Param("now") java.time.LocalDateTime now,
            @Param("afterDueAt") java.time.LocalDateTime afterDueAt,
            @Param("afterPeriodId") UUID afterPeriodId,
            @Param("batchSize") int batchSize);

    @Query("SELECT period.subscriptionId FROM SubscriptionPeriod period WHERE period.subscriptionPeriodId = :periodId")
    java.util.Optional<UUID> findSubscriptionIdByPeriodId(@Param("periodId") UUID periodId);

    @Query(value = "SELECT * FROM subscription_periods WHERE subscription_period_id = :periodId FOR UPDATE SKIP LOCKED", nativeQuery = true)
    java.util.Optional<SubscriptionPeriod> findByIdForUpdateSkipLocked(@Param("periodId") UUID periodId);

    @Query("SELECT period FROM SubscriptionPeriod period WHERE period.subscriptionPeriodId = :periodId")
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<SubscriptionPeriod> findByIdForUpdate(@Param("periodId") UUID periodId);

    @Query(value = """
            SELECT period.subscription_id AS "subscriptionId",
                   period.subscription_period_id AS "periodId"
            FROM subscription_periods period
            JOIN subscriptions subscription ON subscription.subscription_id = period.subscription_id
            WHERE period.user_id = :userId
              AND subscription.product_code IN ('PRO_MONTHLY', 'PRO_SIX_MONTH')
              AND :occurredAt >= period.period_start_at
              AND :occurredAt < period.period_end_at
              AND :occurredAt >= subscription.service_start_at
              AND :occurredAt < subscription.service_end_at
            ORDER BY subscription.created_at DESC, subscription.subscription_id DESC
            LIMIT 1
            """, nativeQuery = true)
    Optional<UsagePeriodCandidate> findUsagePeriod(
            @Param("userId") UUID userId, @Param("occurredAt") LocalDateTime occurredAt);

    @Query(value = """
            SELECT EXISTS (
                SELECT 1 FROM credit_events event
                WHERE event.user_id = :userId
                  AND event.event_type = 'RESERVATION'
                  AND event.status = 'RESERVED'
                  AND event.created_at >= :startAt AND event.created_at < :endAt
            )
            """, nativeQuery = true)
    boolean existsOutstandingReservation(
            @Param("userId") UUID userId,
            @Param("startAt") LocalDateTime startAt,
            @Param("endAt") LocalDateTime endAt);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT period FROM SubscriptionPeriod period WHERE period.subscriptionId = :subscriptionId ORDER BY period.periodIndex")
    List<SubscriptionPeriod> findBySubscriptionIdForUpdate(@Param("subscriptionId") UUID subscriptionId);

    @Query(value = """
            SELECT EXISTS (
                SELECT 1 FROM credit_events event
                WHERE event.user_id = :userId
                  AND event.event_type = 'RESERVATION'
                  AND event.status = 'SETTLED'
                  AND event.committed_amount > 0
                  AND event.created_at >= :startAt AND event.created_at < :endAt
            )
            """, nativeQuery = true)
    boolean existsCommittedUsage(
            @Param("userId") UUID userId,
            @Param("startAt") LocalDateTime startAt,
            @Param("endAt") LocalDateTime endAt);
}
