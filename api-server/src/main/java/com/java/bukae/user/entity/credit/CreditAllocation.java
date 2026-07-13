package com.java.bukae.user.entity.credit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.NonNull;
import org.hibernate.annotations.Check;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Table(name = "credit_allocations",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_credit_allocations_event_bucket",
                        columnNames = {"credit_event_id", "credit_bucket_id"})
        },
        indexes = {
                @Index(name = "idx_credit_allocations_user_created", columnList = "user_id, created_at"),
                @Index(name = "idx_credit_allocations_bucket", columnList = "credit_bucket_id")
        })
@Check(constraints = "amount <> 0")
@EntityListeners(AuditingEntityListener.class)
public class CreditAllocation {

    @Id
    @Column(name = "allocation_id", nullable = false, columnDefinition = "uuid")
    @NonNull
    private UUID allocationId;

    @Column(name = "user_id", nullable = false, columnDefinition = "uuid")
    @NonNull
    private UUID userId;

    @Column(name = "credit_event_id", nullable = false, columnDefinition = "uuid")
    @NonNull
    private UUID creditEventId;

    @Column(name = "credit_bucket_id", nullable = false, columnDefinition = "uuid")
    @NonNull
    private UUID creditBucketId;

    @Column(name = "amount", nullable = false)
    @NonNull
    private Long amount;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;
}
