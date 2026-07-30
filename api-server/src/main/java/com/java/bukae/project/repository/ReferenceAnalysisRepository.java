package com.java.bukae.project.repository;

import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ReferenceAnalysisRepository extends JpaRepository<ReferenceAnalysis, UUID> {
    Optional<ReferenceAnalysis> findByReferenceAnalysisIdAndUserId(UUID referenceAnalysisId, UUID userId);

    Optional<ReferenceAnalysis> findByUserIdAndIdempotencyKey(UUID userId, String idempotencyKey);

    Optional<ReferenceAnalysis> findBySourceIdAndUserId(UUID sourceId, UUID userId);

    Optional<ReferenceAnalysis> findBySourceId(UUID sourceId);

    List<ReferenceAnalysis> findAllBySourceIdInAndUserId(Collection<UUID> sourceIds, UUID userId);

    @Query("""
            select distinct analysis
            from ReferenceAnalysis analysis
            left join analysis.categories category
            where analysis.userId = :userId
              and (:status is null or analysis.status = :status)
              and (:categoryId is null or category.categoryId = :categoryId)
            """)
    Page<ReferenceAnalysis> findHistory(
            @Param("userId") UUID userId,
            @Param("status") ReferenceAnalysisStatus status,
            @Param("categoryId") UUID categoryId,
            Pageable pageable
    );
}
