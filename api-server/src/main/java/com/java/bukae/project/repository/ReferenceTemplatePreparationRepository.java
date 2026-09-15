package com.java.bukae.project.repository;

import com.java.bukae.project.entity.ReferenceTemplatePreparation;
import com.java.bukae.project.entity.ReferenceTemplatePreparationStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

public interface ReferenceTemplatePreparationRepository extends JpaRepository<ReferenceTemplatePreparation, UUID> {

    Optional<ReferenceTemplatePreparation> findTopByProjectIdOrderByCreatedAtDesc(UUID projectId);

    Optional<ReferenceTemplatePreparation> findByPreparationIdAndProjectId(UUID preparationId, UUID projectId);

    Optional<ReferenceTemplatePreparation> findTopByProjectIdAndBenchmarkAnalysisIdAndStatusInOrderByCreatedAtDesc(
            UUID projectId,
            UUID benchmarkAnalysisId,
            Collection<ReferenceTemplatePreparationStatus> statuses
    );
}
