package com.java.bukae.user.entity.purchase;

import com.java.bukae.common.BaseTimeEntity;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.Check;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Table(name = "top_up_purchases",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_top_up_purchases_idempotency", columnNames = "idempotency_key"),
                @UniqueConstraint(name = "uk_top_up_purchases_payment_reference", columnNames = "payment_reference")
        },
        indexes = {
                @Index(name = "idx_top_up_purchases_user_created", columnList = "user_id, created_at"),
                @Index(name = "idx_top_up_purchases_subscription", columnList = "qualifying_subscription_id")
        })
@Check(constraints = "policy_version = 'v1' and credit_amount = 7000 and price_krw in (9900, 10000)")
public class TopUpPurchase extends BaseTimeEntity {
    @Id
    @Column(name = "purchase_id", nullable = false, columnDefinition = "uuid")
    private UUID purchaseId;
    @Column(name = "user_id", nullable = false, columnDefinition = "uuid")
    private UUID userId;
    @Column(name = "qualifying_subscription_id", columnDefinition = "uuid")
    private UUID qualifyingSubscriptionId;
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private TopUpPurchaseStatus status;
    @Column(name = "policy_version", nullable = false, length = 30)
    private String policyVersion;
    @Column(name = "price_krw", nullable = false)
    private Long priceKrw;
    @Column(name = "credit_amount", nullable = false)
    private Long creditAmount;
    @Column(name = "idempotency_key", nullable = false, length = 180)
    private String idempotencyKey;
    @Column(name = "payment_reference", length = 180)
    private String paymentReference;
    @Column(name = "paid_at")
    private LocalDateTime paidAt;
    @Column(name = "refunded_at")
    private LocalDateTime refundedAt;
    @Column(name = "refund_requested_at")
    private LocalDateTime refundRequestedAt;
    @Column(name = "refund_attempt_id", columnDefinition = "uuid")
    private UUID refundAttemptId;
    @Column(name = "review_reason", length = 255)
    private String reviewReason;
    @Enumerated(EnumType.STRING)
    @Column(name = "refund_provider_status", length = 30)
    private TopUpRefundProviderStatus refundProviderStatus;
    @Version
    @Column(name = "version", nullable = false)
    @Builder.Default
    private Long version = 0L;

    public void attachPaymentReference(String reference) {
        if (status != TopUpPurchaseStatus.CREATED || reference == null || reference.isBlank()) {
            throw new IllegalStateException("생성 상태의 구매에만 결제 참조를 연결할 수 있습니다.");
        }
        if (paymentReference != null && !paymentReference.equals(reference)) {
            throw new IllegalStateException("이미 다른 결제 참조가 연결되었습니다.");
        }
        paymentReference = reference;
    }

    public void markPaid(LocalDateTime at) {
        if (status == TopUpPurchaseStatus.PAID) return;
        if (status != TopUpPurchaseStatus.CREATED) throw new IllegalStateException("생성 상태의 구매만 결제 완료할 수 있습니다.");
        status = TopUpPurchaseStatus.PAID;
        paidAt = at;
    }

    public void markRefunded(LocalDateTime at) {
        if (status == TopUpPurchaseStatus.REFUNDED) return;
        if (status != TopUpPurchaseStatus.CREATED && status != TopUpPurchaseStatus.PAID
                && status != TopUpPurchaseStatus.REFUND_PENDING
                && status != TopUpPurchaseStatus.REVIEW_REQUIRED) {
            throw new IllegalStateException("환불 가능한 구매 상태가 아닙니다.");
        }
        status = TopUpPurchaseStatus.REFUNDED;
        refundedAt = at;
    }

    public void markRefundPending(LocalDateTime at) {
        if (status == TopUpPurchaseStatus.REFUND_PENDING) return;
        if (status != TopUpPurchaseStatus.PAID) throw new IllegalStateException("결제 완료 구매만 환불 준비할 수 있습니다.");
        status = TopUpPurchaseStatus.REFUND_PENDING;
        refundRequestedAt = at;
        if (refundAttemptId == null) refundAttemptId = UUID.randomUUID();
        reviewReason = null;
        refundProviderStatus = TopUpRefundProviderStatus.PREPARED;
    }

    public void markRefundProviderCallStarted() {
        if (refundProviderStatus == TopUpRefundProviderStatus.CALL_STARTED) return;
        if (refundProviderStatus != TopUpRefundProviderStatus.PREPARED) {
            throw new IllegalStateException("준비된 충전 환불만 provider 호출을 시작할 수 있습니다.");
        }
        refundProviderStatus = TopUpRefundProviderStatus.CALL_STARTED;
        markReviewRequired("TOP_UP_REFUND_PROVIDER_CALL_STARTED");
    }

    public void recordRefundProviderStatus(TopUpRefundProviderStatus providerStatus, String reason) {
        if (providerStatus == null || providerStatus == TopUpRefundProviderStatus.PREPARED
                || providerStatus == TopUpRefundProviderStatus.CALL_STARTED) {
            throw new IllegalArgumentException("terminal 또는 unknown provider 상태가 필요합니다.");
        }
        if (refundProviderStatus == TopUpRefundProviderStatus.SUCCEEDED
                && providerStatus != TopUpRefundProviderStatus.SUCCEEDED) {
            throw new IllegalStateException("provider 성공 상태는 되돌릴 수 없습니다.");
        }
        refundProviderStatus = providerStatus;
        markReviewRequired(reason);
    }

    public void restorePaidAfterRefundFailure() {
        if (status != TopUpPurchaseStatus.REFUND_PENDING && status != TopUpPurchaseStatus.REVIEW_REQUIRED) {
            throw new IllegalStateException("환불 준비 또는 검토 상태만 복구할 수 있습니다.");
        }
        status = TopUpPurchaseStatus.PAID;
        refundRequestedAt = null;
        refundAttemptId = null;
        reviewReason = null;
        refundProviderStatus = null;
    }

    public void markReviewRequired(String reason) {
        if (status == TopUpPurchaseStatus.REFUNDED) return;
        status = TopUpPurchaseStatus.REVIEW_REQUIRED;
        reviewReason = reason == null || reason.isBlank() ? "payment reconciliation required" : reason;
    }

    public void markPaidReviewRequired(LocalDateTime at, String reason) {
        if (paidAt == null) paidAt = at;
        markReviewRequired(reason);
    }

    public void markProviderPaidConflict(LocalDateTime at, String reason) {
        if (status == TopUpPurchaseStatus.CREATED || status == TopUpPurchaseStatus.PAID) {
            throw new IllegalStateException("결제 완료 충돌을 기록할 수 없는 구매 상태입니다.");
        }
        if (paidAt == null) paidAt = at;
        if (status == TopUpPurchaseStatus.REVIEW_REQUIRED) return;
        reviewReason = reason == null || reason.isBlank() ? "provider paid reconciliation required" : reason;
        if (status != TopUpPurchaseStatus.REFUND_PENDING && status != TopUpPurchaseStatus.REFUNDED) {
            status = TopUpPurchaseStatus.REVIEW_REQUIRED;
        }
    }

    public void markFailed() {
        if (status != TopUpPurchaseStatus.CREATED) throw new IllegalStateException("생성 상태의 구매만 실패 처리할 수 있습니다.");
        status = TopUpPurchaseStatus.FAILED;
    }
}
