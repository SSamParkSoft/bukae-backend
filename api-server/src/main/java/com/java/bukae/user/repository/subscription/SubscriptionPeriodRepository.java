package com.java.bukae.user.repository.subscription;

import com.java.bukae.user.entity.subscription.SubscriptionPeriod;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface SubscriptionPeriodRepository extends JpaRepository<SubscriptionPeriod, UUID> {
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
            WHERE period.status = 'SCHEDULED'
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
}
