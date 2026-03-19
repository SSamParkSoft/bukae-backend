package com.java.bukae.project.repository;

import com.java.bukae.project.entity.GenerationRequest;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface GenerationRequestRepository extends JpaRepository<GenerationRequest, UUID> {

    Optional<GenerationRequest> findTopByProjectIdOrderByCreatedAtDesc(UUID projectId);

    Optional<GenerationRequest> findByGenerationRequestIdAndProjectId(UUID generationRequestId, UUID projectId);
}
