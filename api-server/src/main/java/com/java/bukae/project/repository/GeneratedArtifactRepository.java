package com.java.bukae.project.repository;

import com.java.bukae.project.entity.GeneratedArtifact;
import com.java.bukae.project.entity.GeneratedArtifactType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface GeneratedArtifactRepository extends JpaRepository<GeneratedArtifact, UUID> {

    List<GeneratedArtifact> findByGenerationRequestIdOrderByCreatedAtAsc(UUID generationRequestId);

    Optional<GeneratedArtifact> findByGenerationRequestIdAndProjectIdAndArtifactType(
            UUID generationRequestId,
            UUID projectId,
            GeneratedArtifactType artifactType
    );
}
