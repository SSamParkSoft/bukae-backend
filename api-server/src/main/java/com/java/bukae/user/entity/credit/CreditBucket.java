package com.java.bukae.user.entity.credit;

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
@Table(name = "credit_buckets",
        uniqueConstraints = @UniqueConstraint(name = "uk_credit_buckets_grant_key", columnNames = "grant_key"),
        indexes = {
                @Index(name = "idx_credit_buckets_fifo", columnList = "user_id, bucket_type, expires_at, granted_at"),
                @Index(name = "idx_credit_buckets_expiry", columnList = "expires_at")
        })
@Check(constraints = "granted_amount > 0 and available_amount >= 0 and reserved_amount >= 0 and refund_held_amount >= 0 and available_amount + reserved_amount + refund_held_amount <= granted_amount")
public class CreditBucket extends BaseTimeEntity {
    @Id @Column(name = "bucket_id", nullable = false, columnDefinition = "uuid") @NonNull
    private UUID bucketId;
    @Column(name = "user_id", nullable = false, columnDefinition = "uuid") @NonNull
    private UUID userId;
    @Enumerated(EnumType.STRING) @Column(name = "bucket_type", nullable = false, length = 30) @NonNull
    private CreditBucketType bucketType;
    @Column(name = "grant_key", nullable = false, length = 180) @NonNull
    private String grantKey;
    @Column(name = "granted_amount", nullable = false) @NonNull
    private Long grantedAmount;
    @Column(name = "available_amount", nullable = false) @NonNull
    private Long availableAmount;
    @Column(name = "reserved_amount", nullable = false) @Builder.Default @NonNull
    private Long reservedAmount = 0L;
    @Column(name = "refund_held_amount", nullable = false) @Builder.Default @NonNull
    private Long refundHeldAmount = 0L;
    @Column(name = "granted_at", nullable = false) @NonNull
    private LocalDateTime grantedAt;
    @Column(name = "expires_at")
    private LocalDateTime expiresAt;
    @Version @Column(name = "version", nullable = false) @Builder.Default
    private Long version = 0L;

    public void reserve(long amount) {
        if (amount <= 0 || availableAmount < amount) throw new IllegalArgumentException("예약 가능 금액을 초과했습니다.");
        availableAmount -= amount;
        reservedAmount += amount;
    }

    public void commit(long amount) {
        if (amount < 0 || reservedAmount < amount) throw new IllegalArgumentException("예약 금액을 초과했습니다.");
        reservedAmount -= amount;
    }

    public void release(long amount, LocalDateTime releasedAt, boolean systemFailure) {
        if (amount < 0 || reservedAmount < amount) throw new IllegalArgumentException("예약 금액을 초과했습니다.");
        reservedAmount -= amount;
        availableAmount += amount;
        if (systemFailure && expiresAt != null && !expiresAt.isAfter(releasedAt)) {
            expiresAt = releasedAt.plusHours(24);
        }
    }

    public long expireAvailable() {
        long expired = availableAmount;
        availableAmount = 0L;
        return expired;
    }

    public long closeForWithdrawal() {
        if (reservedAmount != 0L || refundHeldAmount != 0L) {
            throw new IllegalStateException("예약 또는 환불 보류 크레딧은 탈퇴 종료할 수 없습니다.");
        }
        long closed = availableAmount;
        availableAmount = 0L;
        return closed;
    }

    public long holdUnusedTopUpForRefund() {
        if (bucketType != CreditBucketType.TOP_UP || reservedAmount != 0L || refundHeldAmount != 0L
                || !availableAmount.equals(grantedAmount)) {
            throw new IllegalStateException("사용 또는 예약된 충전 크레딧은 환불 보류할 수 없습니다.");
        }
        refundHeldAmount = availableAmount;
        availableAmount = 0L;
        return refundHeldAmount;
    }

    public void completeTopUpRefundHold() {
        if (bucketType != CreditBucketType.TOP_UP || !refundHeldAmount.equals(grantedAmount)
                || availableAmount != 0L || reservedAmount != 0L) {
            throw new IllegalStateException("완료할 충전 환불 보류가 없습니다.");
        }
        refundHeldAmount = 0L;
    }

    public long releaseTopUpRefundHold() {
        if (bucketType != CreditBucketType.TOP_UP || refundHeldAmount == 0L
                || availableAmount != 0L || reservedAmount != 0L) {
            throw new IllegalStateException("복구할 충전 환불 보류가 없습니다.");
        }
        long released = refundHeldAmount;
        refundHeldAmount = 0L;
        availableAmount = released;
        return released;
    }

    public long holdUnusedPlanForRefund() {
        if (bucketType != CreditBucketType.PRO_PLAN || reservedAmount != 0L || refundHeldAmount != 0L
                || !availableAmount.equals(grantedAmount)) {
            throw new IllegalStateException("사용 또는 예약된 구독 크레딧은 환불 보류할 수 없습니다.");
        }
        refundHeldAmount = availableAmount;
        availableAmount = 0L;
        return refundHeldAmount;
    }

    public void completePlanRefundHold() {
        if (bucketType != CreditBucketType.PRO_PLAN || !refundHeldAmount.equals(grantedAmount)
                || availableAmount != 0L || reservedAmount != 0L) {
            throw new IllegalStateException("완료할 구독 환불 보류가 없습니다.");
        }
        refundHeldAmount = 0L;
    }

    public long releasePlanRefundHold() {
        if (bucketType != CreditBucketType.PRO_PLAN || refundHeldAmount == 0L
                || availableAmount != 0L || reservedAmount != 0L) {
            throw new IllegalStateException("복구할 구독 환불 보류가 없습니다.");
        }
        long released = refundHeldAmount;
        refundHeldAmount = 0L;
        availableAmount = released;
        return released;
    }
}
