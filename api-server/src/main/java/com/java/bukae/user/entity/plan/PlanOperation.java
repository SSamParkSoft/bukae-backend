package com.java.bukae.user.entity.plan;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Check;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Table(name = "plan_operations", uniqueConstraints = {
        @UniqueConstraint(name = "uk_plan_operations_operation", columnNames = "operation_id"),
        @UniqueConstraint(name = "uk_plan_operations_user_idempotency", columnNames = {"user_id", "idempotency_key"})
}, indexes = {
        @Index(name = "idx_plan_operations_beta_count", columnList = "user_id, access_basis, operation_type, status"),
        @Index(name = "idx_plan_operations_refund_use", columnList = "subscription_id, admitted_at"),
        @Index(name = "idx_plan_operations_user_status", columnList = "user_id, status")
})
@Check(constraints = """
        ((operation_id is not null and idempotency_key is null) or (operation_id is null and idempotency_key is not null))
        and ((access_basis = 'GIFT') = (gift_grant_id is not null))
        """)
public class PlanOperation {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "plan_operation_id", nullable = false, columnDefinition = "uuid")
    private UUID planOperationId;

    @Column(name = "operation_id", columnDefinition = "uuid")
    private UUID operationId;

    @Column(name = "user_id", nullable = false, columnDefinition = "uuid")
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "operation_type", nullable = false, length = 30)
    private PlanOperationType operationType;

    @Enumerated(EnumType.STRING)
    @Column(name = "resource_type", nullable = false, length = 30)
    private PlanResourceType resourceType;

    @Column(name = "resource_id", nullable = false, columnDefinition = "uuid")
    private UUID resourceId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private PlanOperationStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "access_basis", nullable = false, length = 20)
    private PlanAccessBasis accessBasis;

    @Column(name = "subscription_id", columnDefinition = "uuid")
    private UUID subscriptionId;

    @Column(name = "gift_grant_id", columnDefinition = "uuid")
    private UUID giftGrantId;

    @Column(name = "idempotency_key", length = 200)
    private String idempotencyKey;

    @Column(name = "admitted_at", nullable = false)
    private LocalDateTime admittedAt;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    @Version
    @Column(name = "version", nullable = false)
    @Builder.Default
    private Long version = 0L;

    public void succeed(LocalDateTime at) {
        if (status == PlanOperationStatus.IN_FLIGHT) {
            status = PlanOperationStatus.SUCCEEDED;
            completedAt = at;
        }
    }

    public void fail(LocalDateTime at) {
        if (status == PlanOperationStatus.IN_FLIGHT) {
            status = PlanOperationStatus.FAILED;
            completedAt = at;
        }
    }
}
