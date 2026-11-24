package com.java.bukae.user.entity.subscription;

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
@Table(name = "subscriptions", indexes = {
        @Index(name = "idx_subscriptions_user_created", columnList = "user_id, created_at"),
        @Index(name = "idx_subscriptions_status_end", columnList = "status, service_end_at")
})
@Check(constraints = "total_price_krw > 0 and term_months > 0 and service_end_at > service_start_at"
        + " and (gift_deferred_until is null or gift_deferred_until > service_end_at)")
public class Subscription extends BaseTimeEntity {
    @Id @Column(name = "subscription_id", nullable = false, columnDefinition = "uuid")
    private UUID subscriptionId;
    @Column(name = "user_id", nullable = false, columnDefinition = "uuid")
    private UUID userId;
    @Enumerated(EnumType.STRING) @Column(name = "product_code", nullable = false, length = 30)
    private ProductCode productCode;
    @Enumerated(EnumType.STRING) @Column(name = "status", nullable = false, length = 30)
    private SubscriptionStatus status;
    @Column(name = "service_start_at", nullable = false)
    private LocalDateTime serviceStartAt;
    @Column(name = "service_end_at", nullable = false)
    private LocalDateTime serviceEndAt;
    @Column(name = "gift_deferred_until")
    private LocalDateTime giftDeferredUntil;
    @Column(name = "total_price_krw", nullable = false)
    private Long totalPriceKrw;
    @Column(name = "term_months", nullable = false)
    private Integer termMonths;
    @Column(name = "policy_version", nullable = false, length = 30)
    private String policyVersion;
    @Column(name = "cancel_requested_at")
    private LocalDateTime cancelRequestedAt;
    @Column(name = "ended_at")
    private LocalDateTime endedAt;
    @Column(name = "refund_requested_at")
    private LocalDateTime refundRequestedAt;
    @Column(name = "refund_attempt_id", columnDefinition = "uuid")
    private UUID refundAttemptId;
    @Column(name = "refund_amount_krw")
    private Long refundAmountKrw;
    @Column(name = "refund_review_reason", length = 255)
    private String refundReviewReason;
    @Enumerated(EnumType.STRING)
    @Column(name = "refund_provider_status", length = 30)
    private SubscriptionRefundProviderStatus refundProviderStatus;
    @Enumerated(EnumType.STRING)
    @Column(name = "refund_previous_status", length = 30)
    private SubscriptionStatus refundPreviousStatus;
    @Version @Column(name = "version", nullable = false)
    @Builder.Default
    private Long version = 0L;

    /** Moves the billing boundary while preserving the paid term used by refund and ledger readers. */
    public void deferRenewalUntil(LocalDateTime until) {
        if (until == null || !until.isAfter(serviceEndAt)) {
            throw new IllegalArgumentException("선물 이용 종료일은 유료 이용 종료일 이후여야 합니다.");
        }
        giftDeferredUntil = until;
    }

    /** Cutoff for renewal or scheduled cancellation, including a gift immediately after the paid term. */
    public LocalDateTime effectiveServiceEndAt() {
        return giftDeferredUntil == null ? serviceEndAt : giftDeferredUntil;
    }

    public void scheduleCancellation() {
        scheduleCancellation(LocalDateTime.now());
    }

    public void scheduleCancellation(LocalDateTime at) {
        if (status == SubscriptionStatus.CANCEL_SCHEDULED) return;
        if (status != SubscriptionStatus.ACTIVE) {
            throw new IllegalStateException("활성 구독만 취소 예약할 수 있습니다.");
        }
        status = SubscriptionStatus.CANCEL_SCHEDULED;
        cancelRequestedAt = at;
    }

    public void resumeCancellation() {
        resumeCancellation(LocalDateTime.now());
    }

    public void resumeCancellation(LocalDateTime now) {
        if (status == SubscriptionStatus.ACTIVE) return;
        if (status != SubscriptionStatus.CANCEL_SCHEDULED) {
            throw new IllegalStateException("취소 예약 구독만 취소를 철회할 수 있습니다.");
        }
        LocalDateTime effectiveEndAt = effectiveServiceEndAt();
        if (now == null || effectiveEndAt == null || !effectiveEndAt.isAfter(now)) {
            throw new IllegalStateException("서비스 기간이 끝난 구독은 취소를 철회할 수 없습니다.");
        }
        status = SubscriptionStatus.ACTIVE;
        cancelRequestedAt = null;
    }

    public void end() {
        end(LocalDateTime.now());
    }

    public void end(LocalDateTime at) {
        if (status == SubscriptionStatus.ENDED) return;
        if (status != SubscriptionStatus.ACTIVE && status != SubscriptionStatus.CANCEL_SCHEDULED) {
            throw new IllegalStateException("진행 중 구독만 종료할 수 있습니다.");
        }
        status = SubscriptionStatus.ENDED;
        endedAt = at;
    }

    public void markRefunded() {
        if (status == SubscriptionStatus.REFUNDED) return;
        if (status == SubscriptionStatus.ENDED) {
            throw new IllegalStateException("종료 구독을 환불 상태로 전환할 수 없습니다.");
        }
        status = SubscriptionStatus.REFUNDED;
    }

    public void prepareRefund(UUID attemptId, long amountKrw, LocalDateTime at) {
        if (status == SubscriptionStatus.REFUND_PENDING && refundAttemptId.equals(attemptId)) return;
        if (status != SubscriptionStatus.ACTIVE && status != SubscriptionStatus.CANCEL_SCHEDULED) {
            throw new IllegalStateException("진행 중 구독만 환불 준비할 수 있습니다.");
        }
        refundPreviousStatus = status;
        refundAttemptId = attemptId;
        refundAmountKrw = amountKrw;
        refundRequestedAt = at;
        refundReviewReason = null;
        refundProviderStatus = SubscriptionRefundProviderStatus.PREPARED;
        status = SubscriptionStatus.REFUND_PENDING;
    }

    public void markRefundProviderCallStarted() {
        if (refundProviderStatus == SubscriptionRefundProviderStatus.CALL_STARTED) return;
        if (refundProviderStatus != SubscriptionRefundProviderStatus.PREPARED) {
            throw new IllegalStateException("준비된 구독 환불만 provider 호출을 시작할 수 있습니다.");
        }
        refundProviderStatus = SubscriptionRefundProviderStatus.CALL_STARTED;
        markRefundReviewRequired("SUBSCRIPTION_REFUND_PROVIDER_CALL_STARTED");
    }

    public void recordRefundProviderStatus(SubscriptionRefundProviderStatus providerStatus, String reason) {
        if (providerStatus == null || providerStatus == SubscriptionRefundProviderStatus.PREPARED
                || providerStatus == SubscriptionRefundProviderStatus.CALL_STARTED) {
            throw new IllegalArgumentException("terminal 또는 unknown provider 상태가 필요합니다.");
        }
        if (refundProviderStatus == SubscriptionRefundProviderStatus.SUCCEEDED && providerStatus != refundProviderStatus) {
            throw new IllegalStateException("provider 성공 상태는 되돌릴 수 없습니다.");
        }
        refundProviderStatus = providerStatus;
        markRefundReviewRequired(reason);
    }

    public void markRefundReviewRequired(String reason) {
        if (status == SubscriptionStatus.REFUNDED) return;
        if (status != SubscriptionStatus.REFUND_PENDING && status != SubscriptionStatus.REVIEW_REQUIRED) {
            throw new IllegalStateException("환불 준비 구독만 검토 상태로 전환할 수 있습니다.");
        }
        status = SubscriptionStatus.REVIEW_REQUIRED;
        refundReviewReason = reason == null || reason.isBlank() ? "subscription refund reconciliation required" : reason;
    }

    public void completeRefund(LocalDateTime at) {
        if (status == SubscriptionStatus.REFUNDED) return;
        if (status != SubscriptionStatus.REFUND_PENDING && status != SubscriptionStatus.REVIEW_REQUIRED) {
            throw new IllegalStateException("환불 준비 구독만 완료할 수 있습니다.");
        }
        refundReviewReason = null;
        status = SubscriptionStatus.REFUNDED;
        endedAt = at;
    }

    public void compensateRefund() {
        compensateRefund(null);
    }

    public void compensateRefund(String reason) {
        if (status != SubscriptionStatus.REFUND_PENDING && status != SubscriptionStatus.REVIEW_REQUIRED) {
            throw new IllegalStateException("환불 준비 구독만 복구할 수 있습니다.");
        }
        status = refundPreviousStatus;
        refundRequestedAt = null;
        refundAttemptId = null;
        refundAmountKrw = null;
        refundReviewReason = reason == null || reason.isBlank() ? null : reason;
        refundPreviousStatus = null;
        refundProviderStatus = null;
    }
}
