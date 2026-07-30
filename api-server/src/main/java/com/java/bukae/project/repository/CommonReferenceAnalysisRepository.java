package com.java.bukae.project.repository;

import com.java.bukae.project.entity.CommonReferenceAnalysis;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface CommonReferenceAnalysisRepository extends JpaRepository<CommonReferenceAnalysis, UUID> {
    Optional<CommonReferenceAnalysis> findByCommonAnalysisIdAndUserId(UUID commonAnalysisId, UUID userId);

    Optional<CommonReferenceAnalysis> findByUserIdAndIdempotencyKey(UUID userId, String idempotencyKey);
}
