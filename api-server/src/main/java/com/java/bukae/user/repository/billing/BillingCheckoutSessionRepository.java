package com.java.bukae.user.repository.billing;

import com.java.bukae.user.entity.billing.BillingCheckoutSession;
import com.java.bukae.user.entity.billing.BillingCheckoutStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

public interface BillingCheckoutSessionRepository extends JpaRepository<BillingCheckoutSession, UUID> {

    @Query(value = "SELECT pg_advisory_xact_lock(hashtextextended(CAST(:key AS text), 934))", nativeQuery = true)
    void lockIdempotencyKey(@Param("key") String key);

    Optional<BillingCheckoutSession> findByUserIdAndIdempotencyKey(UUID userId, String idempotencyKey);

    boolean existsByUserIdAndStatusAndCheckoutSessionIdNot(
            UUID userId, BillingCheckoutStatus status, UUID checkoutSessionId);

    boolean existsByUserIdAndStatusIn(UUID userId, Collection<BillingCheckoutStatus> statuses);

    boolean existsByUserIdAndStatusInAndExpiresAtAfter(
            UUID userId, Collection<BillingCheckoutStatus> statuses, LocalDateTime now);

    Optional<BillingCheckoutSession> findByProviderOrderId(String providerOrderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT session FROM BillingCheckoutSession session WHERE session.checkoutSessionId = :id")
    Optional<BillingCheckoutSession> findByIdForUpdate(@Param("id") UUID checkoutSessionId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT session FROM BillingCheckoutSession session "
            + "WHERE session.userId = :userId AND session.idempotencyKey = :idempotencyKey")
    Optional<BillingCheckoutSession> findByUserIdAndIdempotencyKeyForUpdate(
            @Param("userId") UUID userId,
            @Param("idempotencyKey") String idempotencyKey);
}
