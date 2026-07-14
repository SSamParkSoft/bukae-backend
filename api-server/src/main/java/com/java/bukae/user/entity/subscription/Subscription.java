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
@Check(constraints = "total_price_krw > 0 and monthly_credits > 0 and term_months > 0 and period_count > 0 and refund_per_period_krw >= 0 and service_end_at > service_start_at")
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
    @Column(name = "total_price_krw", nullable = false)
    private Long totalPriceKrw;
    @Column(name = "monthly_credits", nullable = false)
    private Long monthlyCredits;
    @Column(name = "term_months", nullable = false)
    private Integer termMonths;
    @Column(name = "period_count", nullable = false)
    private Integer periodCount;
    @Column(name = "refund_per_period_krw", nullable = false)
    private Long refundPerPeriodKrw;
    @Column(name = "policy_version", nullable = false, length = 30)
    private String policyVersion;
    @Version @Column(name = "version", nullable = false)
    @Builder.Default
    private Long version = 0L;

    public void scheduleCancellation() {
        if (status != SubscriptionStatus.ACTIVE) {
            throw new IllegalStateException("활성 구독만 취소 예약할 수 있습니다.");
        }
        status = SubscriptionStatus.CANCEL_SCHEDULED;
    }

    public void end() {
        if (status != SubscriptionStatus.ACTIVE && status != SubscriptionStatus.CANCEL_SCHEDULED) {
            throw new IllegalStateException("진행 중 구독만 종료할 수 있습니다.");
        }
        status = SubscriptionStatus.ENDED;
    }

    public void markRefunded() {
        if (status == SubscriptionStatus.REFUNDED) return;
        if (status == SubscriptionStatus.ENDED) {
            throw new IllegalStateException("종료 구독을 환불 상태로 전환할 수 없습니다.");
        }
        status = SubscriptionStatus.REFUNDED;
    }
}
