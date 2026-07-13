package com.java.bukae.project.repository;

import com.java.bukae.project.entity.GenerationRequest;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

import java.util.Optional;
import java.util.UUID;

public interface GenerationRequestRepository extends JpaRepository<GenerationRequest, UUID> {

    Optional<GenerationRequest> findTopByProjectIdOrderByCreatedAtDesc(UUID projectId);

    Optional<GenerationRequest> findByGenerationRequestIdAndProjectId(UUID generationRequestId, UUID projectId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<GenerationRequest> findForUpdateByGenerationRequestIdAndProjectId(UUID generationRequestId, UUID projectId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query(value = "select * from generation_requests where project_id = :projectId order by created_at desc limit 1 for update", nativeQuery = true)
    Optional<GenerationRequest> findLatestByProjectIdForUpdate(@Param("projectId") UUID projectId);
}
