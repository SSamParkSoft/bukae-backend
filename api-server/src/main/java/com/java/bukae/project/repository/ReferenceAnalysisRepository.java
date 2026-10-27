package com.java.bukae.project.repository;

import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ReferenceAnalysisRepository extends JpaRepository<ReferenceAnalysis, UUID> {
    Optional<ReferenceAnalysis> findByReferenceAnalysisIdAndUserId(UUID referenceAnalysisId, UUID userId);

    @Query("select analysis from ReferenceAnalysis analysis where analysis.referenceAnalysisId = :id and analysis.userId = :userId and analysis.contractVersion = :contractVersion")
    Optional<ReferenceAnalysis> findPublicByReferenceAnalysisIdAndUserId(
            @Param("id") UUID id,
            @Param("userId") UUID userId,
            @Param("contractVersion") String contractVersion
    );

    Optional<ReferenceAnalysis> findByUserIdAndIdempotencyKey(UUID userId, String idempotencyKey);

    Optional<ReferenceAnalysis> findBySourceIdAndUserId(UUID sourceId, UUID userId);

    Optional<ReferenceAnalysis> findBySourceId(UUID sourceId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select analysis from ReferenceAnalysis analysis where analysis.referenceAnalysisId = :id and analysis.userId = :userId")
    Optional<ReferenceAnalysis> findByReferenceAnalysisIdAndUserIdForUpdate(
            @Param("id") UUID id,
            @Param("userId") UUID userId
    );

    Optional<ReferenceAnalysis> findByUserIdAndOriginTypeAndOriginProjectIdAndOriginBenchmarkAnalysisId(
            UUID userId,
            com.java.bukae.project.entity.ReferenceAnalysisOriginType originType,
            UUID originProjectId,
            UUID originBenchmarkAnalysisId
    );

    List<ReferenceAnalysis> findAllBySourceIdInAndUserId(Collection<UUID> sourceIds, UUID userId);

    // Apply filters in both content and count queries so pagination describes the filtered owner set.
    @Query(value = """
            SELECT DISTINCT analysis.*
            FROM reference_analyses analysis
            LEFT JOIN reference_analysis_categories category
              ON category.reference_analysis_id = analysis.reference_analysis_id
            WHERE analysis.user_id = :userId
              AND analysis.contract_version = 'reference_analysis.v3'
              AND (CAST(:platform AS varchar) IS NULL OR analysis.platform = CAST(:platform AS varchar))
              AND (CAST(:status AS varchar) IS NULL OR analysis.status = CAST(:status AS varchar))
              AND (CAST(:categoryId AS uuid) IS NULL OR category.category_id = CAST(:categoryId AS uuid))
              AND (
                    analysis.status <> 'COMPLETED'
                    OR analysis.result_payload ->> 'schemaVersion' = 'reference_analysis.v3'
              )
            ORDER BY analysis.created_at ASC NULLS LAST,
                     analysis.reference_analysis_id ASC
            """,
            countQuery = """
            SELECT COUNT(DISTINCT analysis.reference_analysis_id)
            FROM reference_analyses analysis
            LEFT JOIN reference_analysis_categories category
              ON category.reference_analysis_id = analysis.reference_analysis_id
            WHERE analysis.user_id = :userId
              AND analysis.contract_version = 'reference_analysis.v3'
              AND (CAST(:platform AS varchar) IS NULL OR analysis.platform = CAST(:platform AS varchar))
              AND (CAST(:status AS varchar) IS NULL OR analysis.status = CAST(:status AS varchar))
              AND (CAST(:categoryId AS uuid) IS NULL OR category.category_id = CAST(:categoryId AS uuid))
              AND (
                    analysis.status <> 'COMPLETED'
                    OR analysis.result_payload ->> 'schemaVersion' = 'reference_analysis.v3'
              )
            """,
            nativeQuery = true)
    Page<ReferenceAnalysis> findHistoryCreatedAtAsc(
            @Param("userId") UUID userId,
            @Param("status") String status,
            @Param("categoryId") UUID categoryId,
            @Param("platform") String platform,
            Pageable pageable
    );

    @Query(value = """
            SELECT DISTINCT analysis.*
            FROM reference_analyses analysis
            LEFT JOIN reference_analysis_categories category
              ON category.reference_analysis_id = analysis.reference_analysis_id
            WHERE analysis.user_id = :userId
              AND analysis.contract_version = 'reference_analysis.v3'
              AND (CAST(:platform AS varchar) IS NULL OR analysis.platform = CAST(:platform AS varchar))
              AND (CAST(:status AS varchar) IS NULL OR analysis.status = CAST(:status AS varchar))
              AND (CAST(:categoryId AS uuid) IS NULL OR category.category_id = CAST(:categoryId AS uuid))
              AND (
                    analysis.status <> 'COMPLETED'
                    OR analysis.result_payload ->> 'schemaVersion' = 'reference_analysis.v3'
              )
            ORDER BY analysis.created_at DESC NULLS LAST,
                     analysis.reference_analysis_id ASC
            """,
            countQuery = """
            SELECT COUNT(DISTINCT analysis.reference_analysis_id)
            FROM reference_analyses analysis
            LEFT JOIN reference_analysis_categories category
              ON category.reference_analysis_id = analysis.reference_analysis_id
            WHERE analysis.user_id = :userId
              AND analysis.contract_version = 'reference_analysis.v3'
              AND (CAST(:platform AS varchar) IS NULL OR analysis.platform = CAST(:platform AS varchar))
              AND (CAST(:status AS varchar) IS NULL OR analysis.status = CAST(:status AS varchar))
              AND (CAST(:categoryId AS uuid) IS NULL OR category.category_id = CAST(:categoryId AS uuid))
              AND (
                    analysis.status <> 'COMPLETED'
                    OR analysis.result_payload ->> 'schemaVersion' = 'reference_analysis.v3'
              )
            """,
            nativeQuery = true)
    Page<ReferenceAnalysis> findHistoryCreatedAtDesc(
            @Param("userId") UUID userId,
            @Param("status") String status,
            @Param("categoryId") UUID categoryId,
            @Param("platform") String platform,
            Pageable pageable
    );
}
