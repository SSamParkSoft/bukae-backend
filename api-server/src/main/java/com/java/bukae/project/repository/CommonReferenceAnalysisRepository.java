package com.java.bukae.project.repository;

import com.java.bukae.project.entity.CommonReferenceAnalysis;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;
import java.util.List;
import java.time.LocalDateTime;
import com.java.bukae.project.entity.CommonReferenceAnalysisStatus;

public interface CommonReferenceAnalysisRepository extends JpaRepository<CommonReferenceAnalysis, UUID>, CommonReferenceThumbnailQueryRepository {
    Optional<CommonReferenceAnalysis> findByCommonAnalysisIdAndUserId(UUID commonAnalysisId, UUID userId);

    Optional<CommonReferenceAnalysis> findByUserIdAndIdempotencyKey(UUID userId, String idempotencyKey);

    Page<CommonReferenceAnalysis> findByUserIdAndContractVersionOrderByCreatedAtDescCommonAnalysisIdDesc(
            UUID userId, String contractVersion, Pageable pageable);

    @Query("""
            select analysis from CommonReferenceAnalysis analysis
            where analysis.contractVersion = :contractVersion
              and analysis.status in :statuses
              and analysis.createdAt <= :sweepCutoff
              and (cast(:afterCreatedAt as java.time.LocalDateTime) is null
                   or analysis.createdAt > :afterCreatedAt
                   or (analysis.createdAt = :afterCreatedAt
                       and (cast(:afterId as java.util.UUID) is null or analysis.commonAnalysisId > :afterId)))
              and exists (
                  select operation.planOperationId from PlanOperation operation
                  where operation.operationId = analysis.commonAnalysisId
                    and operation.operationType = com.java.bukae.user.entity.plan.PlanOperationType.IDEATION
                    and operation.status = com.java.bukae.user.entity.plan.PlanOperationStatus.IN_FLIGHT
              )
            order by analysis.createdAt asc, analysis.commonAnalysisId asc
            """)
    List<CommonReferenceAnalysis> findTopAdmittedIdeationCandidates(
            @Param("contractVersion") String contractVersion,
            @Param("statuses") java.util.Collection<CommonReferenceAnalysisStatus> statuses,
            @Param("sweepCutoff") LocalDateTime sweepCutoff,
            @Param("afterCreatedAt") LocalDateTime afterCreatedAt,
            @Param("afterId") UUID afterId,
            Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select analysis from CommonReferenceAnalysis analysis where analysis.commonAnalysisId = :id and analysis.userId = :userId")
    Optional<CommonReferenceAnalysis> findByCommonAnalysisIdAndUserIdForUpdate(
            @Param("id") UUID id,
            @Param("userId") UUID userId
    );
}
