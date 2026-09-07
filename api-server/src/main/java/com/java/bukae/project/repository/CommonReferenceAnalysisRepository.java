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

public interface CommonReferenceAnalysisRepository extends JpaRepository<CommonReferenceAnalysis, UUID>, CommonReferenceThumbnailQueryRepository {
    Optional<CommonReferenceAnalysis> findByCommonAnalysisIdAndUserId(UUID commonAnalysisId, UUID userId);

    Optional<CommonReferenceAnalysis> findByUserIdAndIdempotencyKey(UUID userId, String idempotencyKey);

    Page<CommonReferenceAnalysis> findByUserIdAndContractVersionOrderByCreatedAtDescCommonAnalysisIdDesc(
            UUID userId, String contractVersion, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select analysis from CommonReferenceAnalysis analysis where analysis.commonAnalysisId = :id and analysis.userId = :userId")
    Optional<CommonReferenceAnalysis> findByCommonAnalysisIdAndUserIdForUpdate(
            @Param("id") UUID id,
            @Param("userId") UUID userId
    );
}
