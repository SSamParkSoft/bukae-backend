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

    boolean existsByGrantKey(String grantKey);

    Optional<CreditBucket> findByGrantKey(String grantKey);

    long countByUserId(UUID userId);
    List<CreditBucket> findByUserId(UUID userId);

    @Query("SELECT bucket.userId FROM CreditBucket bucket WHERE bucket.bucketId = :bucketId")
    Optional<UUID> findUserIdByBucketId(@Param("bucketId") UUID bucketId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT bucket FROM CreditBucket bucket
            WHERE bucket.userId = :userId
              AND bucket.availableAmount > 0
              AND (bucket.expiresAt IS NULL OR bucket.expiresAt > :now)
            ORDER BY CASE bucket.bucketType
                WHEN com.java.bukae.user.entity.credit.CreditBucketType.PRO_PLAN THEN 0
                WHEN com.java.bukae.user.entity.credit.CreditBucketType.BETA THEN 1
                ELSE 2 END,
                bucket.expiresAt ASC NULLS LAST,
                bucket.grantedAt ASC,
                bucket.bucketId ASC
            """)
    List<CreditBucket> findAvailableForUpdate(@Param("userId") UUID userId, @Param("now") LocalDateTime now);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT bucket FROM CreditBucket bucket WHERE bucket.bucketId IN :bucketIds")
    List<CreditBucket> findAllByIdForUpdate(@Param("bucketIds") List<UUID> bucketIds);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT bucket FROM CreditBucket bucket WHERE bucket.bucketId = :bucketId")
    Optional<CreditBucket> findByIdForUpdate(@Param("bucketId") UUID bucketId);

    @Query(value = "SELECT * FROM credit_buckets WHERE bucket_id = :bucketId FOR UPDATE SKIP LOCKED", nativeQuery = true)
    Optional<CreditBucket> findByIdForUpdateSkipLocked(@Param("bucketId") UUID bucketId);

    @Query(value = """
            SELECT bucket_id
            FROM credit_buckets
            WHERE bucket_type = 'PRO_PLAN'
              AND expires_at <= :now
              AND available_amount > 0
            ORDER BY expires_at, bucket_id
            LIMIT :batchSize
            """, nativeQuery = true)
    List<UUID> findExpiredPlanBucketIds(
            @Param("now") LocalDateTime now,
            @Param("batchSize") int batchSize);
}
