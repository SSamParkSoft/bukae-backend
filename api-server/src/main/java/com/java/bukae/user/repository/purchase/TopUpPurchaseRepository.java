package com.java.bukae.user.repository.purchase;

import com.java.bukae.user.entity.purchase.TopUpPurchase;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import com.java.bukae.user.entity.purchase.TopUpPurchaseStatus;

public interface TopUpPurchaseRepository extends JpaRepository<TopUpPurchase, UUID> {
    boolean existsByUserIdAndStatusIn(UUID userId, Collection<TopUpPurchaseStatus> statuses);

    Optional<TopUpPurchase> findByIdempotencyKey(String idempotencyKey);
    Optional<TopUpPurchase> findByPaymentReference(String paymentReference);

    List<TopUpPurchase> findAllByPurchaseIdInAndUserId(Collection<UUID> purchaseIds, UUID userId);

    Optional<TopUpPurchase> findByPurchaseIdAndUserId(UUID purchaseId, UUID userId);

    @Query("SELECT purchase.qualifyingSubscriptionId FROM TopUpPurchase purchase WHERE purchase.purchaseId = :purchaseId")
    Optional<UUID> findQualifyingSubscriptionIdByPurchaseId(@Param("purchaseId") UUID purchaseId);

    @Query(value = "SELECT pg_advisory_xact_lock(hashtextextended(CAST(:key AS text), 935))", nativeQuery = true)
    void lockIdempotencyKey(@Param("key") String key);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT purchase FROM TopUpPurchase purchase WHERE purchase.purchaseId = :purchaseId")
    Optional<TopUpPurchase> findByIdForUpdate(@Param("purchaseId") UUID purchaseId);
}
