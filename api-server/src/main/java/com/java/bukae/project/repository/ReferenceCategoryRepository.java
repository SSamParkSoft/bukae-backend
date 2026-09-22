package com.java.bukae.project.repository;

import com.java.bukae.project.entity.ReferenceCategory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ReferenceCategoryRepository extends JpaRepository<ReferenceCategory, UUID> {
    Optional<ReferenceCategory> findByCategoryIdAndUserId(UUID categoryId, UUID userId);

    Optional<ReferenceCategory> findByUserIdAndNormalizedName(UUID userId, String normalizedName);

    List<ReferenceCategory> findAllByUserIdOrderByNameAsc(UUID userId);

    @Modifying(flushAutomatically = true)
    @Query(value = "DELETE FROM reference_analysis_categories WHERE category_id = :categoryId", nativeQuery = true)
    void deleteReferenceAnalysisLinks(@Param("categoryId") UUID categoryId);

    @Modifying(flushAutomatically = true)
    @Query(value = "DELETE FROM project_reference_categories WHERE category_id = :categoryId", nativeQuery = true)
    void deleteProjectLinks(@Param("categoryId") UUID categoryId);

    @Modifying(flushAutomatically = true)
    @Query(value = "DELETE FROM common_reference_analysis_categories WHERE category_id = :categoryId", nativeQuery = true)
    void deleteCommonAnalysisLinks(@Param("categoryId") UUID categoryId);
}
