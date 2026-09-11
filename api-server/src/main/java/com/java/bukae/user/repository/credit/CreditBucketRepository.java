package com.java.bukae.user.repository.credit;

import com.java.bukae.user.entity.credit.CreditBucket;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.List;

import java.util.Optional;
import java.util.UUID;

public interface CreditBucketRepository extends JpaRepository<CreditBucket, UUID> {
    interface ExpiredBucketCandidate {
        UUID getBucketId();
        LocalDateTime getExpiresAt();
    }

    boolean existsByGrantKey(String grantKey);

    Optional<CreditBucket> findByGrantKey(String grantKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT bucket FROM CreditBucket bucket WHERE bucket.grantKey = :grantKey")
    Optional<CreditBucket> findByGrantKeyForUpdate(@Param("grantKey") String grantKey);

    long countByUserId(UUID userId);
    List<CreditBucket> findByUserId(UUID userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT bucket FROM CreditBucket bucket WHERE bucket.userId = :userId ORDER BY bucket.bucketId")
    List<CreditBucket> findByUserIdForUpdate(@Param("userId") UUID userId);

    @Query("SELECT bucket.userId FROM CreditBucket bucket WHERE bucket.bucketId = :bucketId")
    Optional<UUID> findUserIdByBucketId(@Param("bucketId") UUID bucketId);

    @Query(value = """
            SELECT b.* FROM credit_buckets b
            WHERE b.user_id = :userId
              AND b.available_amount > 0
              AND b.refund_held_amount = 0
              AND (b.expires_at IS NULL OR b.expires_at > :now)
              AND (
                b.bucket_type IN ('BETA', 'TOP_UP') OR (
                  b.bucket_type = 'PRO_PLAN' AND 1 = (
                    SELECT count(*)
                    FROM credit_events e
                    JOIN credit_allocations a ON a.credit_event_id = e.event_id
                    JOIN subscription_periods p ON p.subscription_period_id = e.reference_id
                    JOIN subscriptions s ON s.subscription_id = p.subscription_id
                    WHERE a.credit_bucket_id = b.bucket_id
                      AND e.user_id = b.user_id AND a.user_id = b.user_id
                      AND p.user_id = b.user_id AND s.user_id = b.user_id
                      AND e.event_type = 'GRANT' AND e.status = 'SETTLED'
                      AND e.settlement_reason = 'SUCCESS'
                      AND e.idempotency_key = b.grant_key
                      AND b.grant_key = 'plan:v1:' || p.subscription_id || ':' || p.period_index
                      AND e.requested_amount = e.committed_amount AND e.released_amount = 0
                      AND a.allocated_amount = a.committed_amount AND a.released_amount = 0
                      AND e.requested_amount = b.granted_amount
                      AND a.allocated_amount = b.granted_amount
                      AND b.granted_amount = p.credit_amount
                      AND p.status IN ('SCHEDULED','GRANTED','USED')
                      AND s.status IN ('ACTIVE','CANCEL_SCHEDULED','ENDED')
                  )
                )
              )
            ORDER BY CASE b.bucket_type WHEN 'BETA' THEN 1 WHEN 'PRO_PLAN' THEN 2 WHEN 'TOP_UP' THEN 3 ELSE 4 END,
                     b.expires_at ASC NULLS LAST, b.granted_at ASC, b.bucket_id ASC
            FOR UPDATE OF b
            """, nativeQuery = true)
    List<CreditBucket> findAvailableForUpdate(@Param("userId") UUID userId, @Param("now") LocalDateTime now);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT bucket FROM CreditBucket bucket WHERE bucket.bucketId IN :bucketIds")
    List<CreditBucket> findAllByIdForUpdate(@Param("bucketIds") List<UUID> bucketIds);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT bucket FROM CreditBucket bucket WHERE bucket.bucketId = :bucketId")
    Optional<CreditBucket> findByIdForUpdate(@Param("bucketId") UUID bucketId);

    @Query(value = "SELECT * FROM credit_buckets WHERE bucket_id = :bucketId FOR UPDATE SKIP LOCKED", nativeQuery = true)
    Optional<CreditBucket> findByIdForUpdateSkipLocked(@Param("bucketId") UUID bucketId);

    @Query(value = "SELECT pg_try_advisory_xact_lock(hashtextextended(CAST(:bucketId AS text), 934))", nativeQuery = true)
    boolean tryLockExpiryBucket(@Param("bucketId") UUID bucketId);

    @Query(value = """
            SELECT bucket_id AS "bucketId", expires_at AS "expiresAt"
            FROM credit_buckets
            WHERE bucket_type IN ('PRO_PLAN', 'TOP_UP')
              AND expires_at <= :now
              AND available_amount > 0
              AND (expires_at, bucket_id) > (:afterExpiresAt, :afterBucketId)
            ORDER BY expires_at, bucket_id
            LIMIT :batchSize
            """, nativeQuery = true)
    List<ExpiredBucketCandidate> findExpiredPlanBucketCandidatesAfter(
            @Param("now") LocalDateTime now,
            @Param("afterExpiresAt") LocalDateTime afterExpiresAt,
            @Param("afterBucketId") UUID afterBucketId,
            @Param("batchSize") int batchSize);
}
