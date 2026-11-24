package com.java.bukae.user.repository.plan;

import com.java.bukae.user.entity.plan.ProGiftGrant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

public interface ProGiftGrantRepository extends JpaRepository<ProGiftGrant, UUID> {
    // Different target accounts can receive the same request key by mistake.
    // Serialize the identity check independently of the existing per-account fence.
    @Query(value = "SELECT pg_advisory_xact_lock(hashtextextended(CAST(:requestId AS text), 937))", nativeQuery = true)
    void lockRequestId(@Param("requestId") UUID requestId);

    // At the gift cutoff the entitlement expires immediately, but the prior contract
    // can still be waiting for its scheduled ending or renewal. Do not open a second checkout.
    @Query(value = """
            SELECT EXISTS (SELECT 1 FROM pro_gift_grants WHERE user_id = :userId AND ends_at > :at)
                OR EXISTS (SELECT 1 FROM subscriptions WHERE user_id = :userId
                    AND gift_deferred_until IS NOT NULL AND status IN ('ACTIVE','CANCEL_SCHEDULED','REFUND_PENDING','REVIEW_REQUIRED'))
            """, nativeQuery = true)
    boolean blocksNewPurchase(@Param("userId") UUID userId, @Param("at") LocalDateTime at);

    @Query("select g from ProGiftGrant g where g.userId = :userId and g.startsAt <= :at and g.endsAt > :at")
    Optional<ProGiftGrant> findActive(@Param("userId") UUID userId, @Param("at") LocalDateTime at);

    @Query("select g from ProGiftGrant g where g.userId = :userId and g.endsAt > :at order by g.endsAt desc limit 1")
    Optional<ProGiftGrant> findLatestUnexpired(@Param("userId") UUID userId, @Param("at") LocalDateTime at);

    @Query("select g from ProGiftGrant g where g.userId = :userId and g.endsAt > :at order by g.endsAt limit 1")
    Optional<ProGiftGrant> findEarliestUnexpired(@Param("userId") UUID userId, @Param("at") LocalDateTime at);
}
