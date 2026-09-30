package com.java.bukae.user.repository.plan;

import com.java.bukae.user.entity.plan.PlanAccessBasis;
import com.java.bukae.user.entity.plan.PlanOperation;
import com.java.bukae.user.entity.plan.PlanOperationStatus;
import com.java.bukae.user.entity.plan.PlanOperationType;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

public interface PlanOperationRepository extends JpaRepository<PlanOperation, UUID> {
    java.util.List<PlanOperation> findTop20ByResourceTypeAndStatusOrderByAdmittedAtAsc(
            com.java.bukae.user.entity.plan.PlanResourceType resourceType, PlanOperationStatus status);

    java.util.List<PlanOperation> findByUserIdAndResourceTypeAndResourceIdAndStatus(
            UUID userId, com.java.bukae.user.entity.plan.PlanResourceType resourceType,
            UUID resourceId, PlanOperationStatus status);

    Optional<PlanOperation> findByOperationId(UUID operationId);

    Optional<PlanOperation> findByUserIdAndIdempotencyKey(UUID userId, String idempotencyKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select operation from PlanOperation operation where operation.operationId = :operationId")
    Optional<PlanOperation> findByOperationIdForUpdate(@Param("operationId") UUID operationId);

    long countByUserIdAndAccessBasisAndOperationTypeAndStatus(
            UUID userId, PlanAccessBasis accessBasis, PlanOperationType operationType, PlanOperationStatus status);

    boolean existsBySubscriptionIdAndAdmittedAtGreaterThanEqual(UUID subscriptionId, LocalDateTime paidAt);

    boolean existsByUserIdAndStatus(UUID userId, PlanOperationStatus status);
}
