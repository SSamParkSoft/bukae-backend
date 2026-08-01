package com.java.bukae.project.repository;

import com.java.bukae.project.entity.ReferenceGuideGenerationOperation;
import com.java.bukae.project.entity.ReferenceGuideGenerationOperationStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ReferenceGuideGenerationOperationRepository extends JpaRepository<ReferenceGuideGenerationOperation, UUID> {

    Optional<ReferenceGuideGenerationOperation> findByUserIdAndIdempotencyKey(UUID userId, String idempotencyKey);

    Optional<ReferenceGuideGenerationOperation> findByProjectId(UUID projectId);

    Optional<ReferenceGuideGenerationOperation> findByGenerationRequestId(UUID generationRequestId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select operation from ReferenceGuideGenerationOperation operation where operation.operationId = :operationId")
    Optional<ReferenceGuideGenerationOperation> findForUpdate(@Param("operationId") UUID operationId);

    @Query(value = """
            select reference_guide_generation_operation_id
            from reference_guide_generation_operations
            where status = 'WORKFLOW_STARTED'
              and workflow_run_id is not null
              and workflow_started_at is not null
              and generation_request_id is null
              and credit_event_id is null
              and request_generation_outbox_id is null
            order by workflow_started_at asc, reference_guide_generation_operation_id asc
            for update skip locked
            limit :batchSize
            """, nativeQuery = true)
    List<UUID> findRecoverableOperationIds(@Param("batchSize") int batchSize);

    List<ReferenceGuideGenerationOperation> findTop100ByStatusOrderByCreatedAtAsc(
            ReferenceGuideGenerationOperationStatus status);
}
