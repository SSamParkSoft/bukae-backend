package com.java.bukae.user.entity.credit;

import com.java.bukae.common.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.NonNull;
import org.hibernate.annotations.Check;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Table(name = "credit_buckets",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_credit_buckets_grant_key", columnNames = "grant_key")
        },
        indexes = {
                @Index(name = "idx_credit_buckets_user_expiry", columnList = "user_id, expires_at"),
                @Index(name = "idx_credit_buckets_user_type", columnList = "user_id, bucket_type")
        })
@Check(constraints = "original_amount > 0 and remaining_amount >= 0 and remaining_amount <= original_amount")
public class CreditBucket extends BaseTimeEntity {

    @Id
    @Column(name = "bucket_id", nullable = false, columnDefinition = "uuid")
    @NonNull
    private UUID bucketId;

    @Column(name = "user_id", nullable = false, columnDefinition = "uuid")
    @NonNull
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "bucket_type", nullable = false, length = 30)
    @NonNull
    private CreditBucketType bucketType;

    @Column(name = "grant_key", nullable = false, length = 180)
    @NonNull
    private String grantKey;

    @Column(name = "original_amount", nullable = false)
    @NonNull
    private Long originalAmount;

    @Column(name = "remaining_amount", nullable = false)
    @NonNull
    private Long remainingAmount;

    @Column(name = "granted_at", nullable = false)
    @NonNull
    private LocalDateTime grantedAt;

    @Column(name = "expires_at")
    private LocalDateTime expiresAt;

    @Version
    @Column(name = "version", nullable = false)
    @Builder.Default
    private Long version = 0L;
}
