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
            SELECT EXISTS (
                SELECT 1 FROM credit_events event
                JOIN credit_allocations allocation
                  ON allocation.credit_event_id = event.event_id AND allocation.user_id = event.user_id
                JOIN credit_buckets bucket
                  ON bucket.bucket_id = allocation.credit_bucket_id AND bucket.user_id = event.user_id
                JOIN subscription_periods period
                  ON period.subscription_period_id = :periodId
                JOIN credit_events grant_event
                  ON grant_event.reference_id = period.subscription_period_id
                 AND grant_event.user_id = event.user_id
                 AND grant_event.event_type = 'GRANT'
                 AND grant_event.status = 'SETTLED'
                 AND grant_event.settlement_reason = 'SUCCESS'
                 AND grant_event.idempotency_key = bucket.grant_key
                JOIN credit_allocations grant_allocation
                  ON grant_allocation.credit_event_id = grant_event.event_id
                 AND grant_allocation.credit_bucket_id = bucket.bucket_id
                 AND grant_allocation.user_id = event.user_id
                WHERE event.user_id = :userId
                  AND event.event_type = 'RESERVATION'
                  AND event.status = 'RESERVED'
                  AND period.subscription_id = :subscriptionId
                  AND period.user_id = :userId
                  AND bucket.bucket_type = 'PRO_PLAN'
                  AND bucket.grant_key = 'plan:v1:' || period.subscription_id || ':' || period.period_index
                  AND grant_event.requested_amount = grant_event.committed_amount
                  AND grant_event.released_amount = 0
                  AND grant_allocation.allocated_amount = grant_allocation.committed_amount
                  AND grant_allocation.released_amount = 0
                  AND grant_event.requested_amount = bucket.granted_amount
                  AND grant_allocation.allocated_amount = bucket.granted_amount
                  AND bucket.granted_amount = period.credit_amount
            )
            """, nativeQuery = true)
    boolean existsOutstandingPlanReservation(
            @Param("userId") UUID userId,
            @Param("subscriptionId") UUID subscriptionId,
            @Param("periodId") UUID periodId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT period FROM SubscriptionPeriod period WHERE period.subscriptionId = :subscriptionId ORDER BY period.periodIndex")
    List<SubscriptionPeriod> findBySubscriptionIdForUpdate(@Param("subscriptionId") UUID subscriptionId);

    @Query(value = """
            SELECT EXISTS (
                SELECT 1 FROM credit_events event
                JOIN credit_allocations allocation
                  ON allocation.credit_event_id = event.event_id AND allocation.user_id = event.user_id
                JOIN credit_buckets bucket
                  ON bucket.bucket_id = allocation.credit_bucket_id AND bucket.user_id = event.user_id
                JOIN subscription_periods period
                  ON period.subscription_period_id = :periodId
                JOIN credit_events grant_event
                  ON grant_event.reference_id = period.subscription_period_id
                 AND grant_event.user_id = event.user_id
                 AND grant_event.event_type = 'GRANT'
                 AND grant_event.status = 'SETTLED'
                 AND grant_event.settlement_reason = 'SUCCESS'
                 AND grant_event.idempotency_key = bucket.grant_key
                JOIN credit_allocations grant_allocation
                  ON grant_allocation.credit_event_id = grant_event.event_id
                 AND grant_allocation.credit_bucket_id = bucket.bucket_id
                 AND grant_allocation.user_id = event.user_id
                WHERE event.user_id = :userId
                  AND event.event_type = 'RESERVATION'
                  AND event.status = 'SETTLED'
                  AND allocation.committed_amount > 0
                  AND period.subscription_id = :subscriptionId
                  AND period.user_id = :userId
                  AND bucket.bucket_type = 'PRO_PLAN'
                  AND bucket.grant_key = 'plan:v1:' || period.subscription_id || ':' || period.period_index
                  AND grant_event.requested_amount = grant_event.committed_amount
                  AND grant_event.released_amount = 0
                  AND grant_allocation.allocated_amount = grant_allocation.committed_amount
                  AND grant_allocation.released_amount = 0
                  AND grant_event.requested_amount = bucket.granted_amount
                  AND grant_allocation.allocated_amount = bucket.granted_amount
                  AND bucket.granted_amount = period.credit_amount
            )
            """, nativeQuery = true)
    boolean existsCommittedPlanUsage(
            @Param("userId") UUID userId,
            @Param("subscriptionId") UUID subscriptionId,
            @Param("periodId") UUID periodId);
}
