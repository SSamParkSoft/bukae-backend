package com.java.bukae.user.repository.subscription;

import com.java.bukae.user.entity.subscription.SubscriptionPeriod;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface SubscriptionPeriodRepository extends JpaRepository<SubscriptionPeriod, UUID> {
    List<SubscriptionPeriod> findBySubscriptionIdOrderByPeriodIndex(UUID subscriptionId);
    long countBySubscriptionId(UUID subscriptionId);

    @Query(value = """
            SELECT period.subscription_period_id
            FROM subscription_periods period
            JOIN subscriptions subscription ON subscription.subscription_id = period.subscription_id
            WHERE period.status = 'SCHEDULED'
              AND period.period_start_at <= :now
              AND subscription.status <> 'REFUNDED'
              AND period.period_start_at < subscription.service_end_at
            ORDER BY period.period_start_at, period.subscription_id, period.period_index
            LIMIT :batchSize
            """, nativeQuery = true)
    List<UUID> findDueCandidateIds(
            @Param("now") java.time.LocalDateTime now,
            @Param("batchSize") int batchSize);

    @Query(value = """
            SELECT period.*
            FROM subscription_periods period
            JOIN subscriptions subscription ON subscription.subscription_id = period.subscription_id
            WHERE period.subscription_period_id = :periodId
              AND period.status = 'SCHEDULED'
              AND period.period_start_at <= :now
              AND subscription.status <> 'REFUNDED'
              AND period.period_start_at < subscription.service_end_at
            FOR UPDATE OF period SKIP LOCKED
            """, nativeQuery = true)
    java.util.Optional<SubscriptionPeriod> findDueByIdForUpdateSkipLocked(
            @Param("periodId") UUID periodId,
            @Param("now") java.time.LocalDateTime now);
}
