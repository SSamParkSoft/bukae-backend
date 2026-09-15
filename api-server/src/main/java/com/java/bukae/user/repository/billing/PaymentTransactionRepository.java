package com.java.bukae.user.repository.billing;

import com.java.bukae.user.entity.billing.PaymentTransaction;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import com.java.bukae.user.entity.billing.PaymentTransactionStatus;
import com.java.bukae.user.entity.billing.PaymentOrigin;

public interface PaymentTransactionRepository extends JpaRepository<PaymentTransaction, UUID> {
    boolean existsByUserIdAndStatusIn(UUID userId, Collection<PaymentTransactionStatus> statuses);

    Optional<PaymentTransaction> findTopBySubscriptionIdAndStatusAndPaymentOriginOrderByPaidAtDesc(
            UUID subscriptionId, PaymentTransactionStatus status, PaymentOrigin paymentOrigin);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT payment FROM PaymentTransaction payment
            WHERE payment.subscriptionId = :subscriptionId
              AND payment.status = :status
              AND payment.paymentOrigin = :paymentOrigin
            ORDER BY payment.paidAt DESC
            """)
    List<PaymentTransaction> findBySubscriptionAndStatusAndOriginForUpdate(
            @Param("subscriptionId") UUID subscriptionId,
            @Param("status") PaymentTransactionStatus status,
            @Param("paymentOrigin") PaymentOrigin paymentOrigin,
            Pageable pageable);

    Page<PaymentTransaction> findByUserIdOrderByCreatedAtDescPaymentTransactionIdDesc(
            UUID userId, Pageable pageable);

    Optional<PaymentTransaction> findByPaymentTransactionIdAndUserId(
            UUID paymentTransactionId, UUID userId);

    Optional<PaymentTransaction> findByProviderOrderId(String providerOrderId);

    Optional<PaymentTransaction> findByPaymentReference(String paymentReference);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT payment FROM PaymentTransaction payment WHERE payment.providerOrderId = :providerOrderId")
    Optional<PaymentTransaction> findByProviderOrderIdForUpdate(@Param("providerOrderId") String providerOrderId);

    @Query(value = "SELECT pg_advisory_xact_lock(hashtextextended(CAST(:key AS text), 935))", nativeQuery = true)
    void lockIdempotencyKey(@Param("key") String key);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT payment FROM PaymentTransaction payment WHERE payment.idempotencyKey = :idempotencyKey")
    Optional<PaymentTransaction> findByIdempotencyKeyForUpdate(@Param("idempotencyKey") String idempotencyKey);
}
