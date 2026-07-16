package com.java.bukae.user.entity.billing;

import com.java.bukae.common.BaseTimeEntity;
import com.java.bukae.user.entity.subscription.ProductCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Table(name = "payment_transactions",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_payment_transactions_idempotency_key",
                columnNames = "idempotency_key"))
public class PaymentTransaction extends BaseTimeEntity {
    @Id
    @Column(name = "payment_transaction_id", nullable = false, columnDefinition = "uuid")
    private UUID paymentTransactionId;

    @Column(name = "user_id", nullable = false, columnDefinition = "uuid")
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "product_code", nullable = false, length = 30)
    private ProductCode productCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private PaymentTransactionStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_origin", nullable = false, length = 30)
    private PaymentOrigin paymentOrigin;

    @Column(name = "amount_krw", nullable = false)
    private Long amountKrw;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "idempotency_key", nullable = false, length = 200)
    private String idempotencyKey;

    @Column(name = "payment_reference", unique = true, length = 200)
    private String paymentReference;

    @Column(name = "receipt_url", length = 2048)
    private String receiptUrl;

    @Column(name = "subscription_id", columnDefinition = "uuid")
    private UUID subscriptionId;

    @Column(name = "paid_at")
    private LocalDateTime paidAt;

    @Column(name = "review_reason", length = 255)
    private String reviewReason;

    @Column(name = "status_changed_at", nullable = false)
    private LocalDateTime statusChangedAt;

    @Version
    @Column(name = "version", nullable = false)
    @Builder.Default
    private Long version = 0L;

    public void attachPaymentReference(String reference) {
        this.paymentReference = reference;
    }

    public void markPaid(UUID activatedSubscriptionId, LocalDateTime at) {
        if (status == PaymentTransactionStatus.PAID) return;
        if (status != PaymentTransactionStatus.CREATED || activatedSubscriptionId == null || at == null) {
            throw new IllegalStateException("결제 대기 상태만 구독 활성화로 전환할 수 있습니다.");
        }
        this.status = PaymentTransactionStatus.PAID;
        this.subscriptionId = activatedSubscriptionId;
        this.paidAt = at;
        this.statusChangedAt = at;
    }

    public void markReviewRequired(String reason) {
        markReviewRequired(reason, LocalDateTime.now());
    }

    public void markReviewRequired(String reason, LocalDateTime at) {
        if (status == PaymentTransactionStatus.REFUNDED) return;
        status = PaymentTransactionStatus.REVIEW_REQUIRED;
        reviewReason = reason == null || reason.isBlank() ? "payment reconciliation required" : reason;
        statusChangedAt = at;
    }
}
