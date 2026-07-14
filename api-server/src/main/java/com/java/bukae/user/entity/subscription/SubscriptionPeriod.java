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
@Table(name = "subscription_periods",
        uniqueConstraints = @UniqueConstraint(name = "uk_subscription_periods_index", columnNames = {"subscription_id", "period_index"}),
        indexes = {
                @Index(name = "idx_subscription_periods_user_start", columnList = "user_id, period_start_at"),
                @Index(name = "idx_subscription_periods_status_start", columnList = "status, period_start_at")
        })
@Check(constraints = "period_index > 0 and credit_amount > 0 and refund_amount_krw >= 0 and period_end_at > period_start_at")
public class SubscriptionPeriod extends BaseTimeEntity {
    @Id @Column(name = "subscription_period_id", nullable = false, columnDefinition = "uuid")
    private UUID subscriptionPeriodId;
    @Column(name = "subscription_id", nullable = false, columnDefinition = "uuid")
    private UUID subscriptionId;
    @Column(name = "user_id", nullable = false, columnDefinition = "uuid")
    private UUID userId;
    @Column(name = "period_index", nullable = false)
    private Integer periodIndex;
    @Column(name = "period_start_at", nullable = false)
    private LocalDateTime periodStartAt;
    @Column(name = "period_end_at", nullable = false)
    private LocalDateTime periodEndAt;
    @Enumerated(EnumType.STRING) @Column(name = "status", nullable = false, length = 30)
    private SubscriptionPeriodStatus status;
    @Column(name = "credit_amount", nullable = false)
    private Long creditAmount;
    @Column(name = "refund_amount_krw", nullable = false)
    private Long refundAmountKrw;
    @Version @Column(name = "version", nullable = false)
    @Builder.Default
    private Long version = 0L;

    public void markGranted() {
        if (status != SubscriptionPeriodStatus.SCHEDULED) throw new IllegalStateException("예약 기간만 지급할 수 있습니다.");
        status = SubscriptionPeriodStatus.GRANTED;
    }

    public void markUsed() {
        if (status != SubscriptionPeriodStatus.GRANTED) throw new IllegalStateException("지급 기간만 사용 처리할 수 있습니다.");
        status = SubscriptionPeriodStatus.USED;
    }

    public void markRefunded() {
        if (status == SubscriptionPeriodStatus.REFUNDED) return;
        status = SubscriptionPeriodStatus.REFUNDED;
    }
}
