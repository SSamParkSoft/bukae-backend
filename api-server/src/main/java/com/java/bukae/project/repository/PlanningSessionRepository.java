package com.java.bukae.project.repository;

import com.java.bukae.project.entity.PlanningSession;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface PlanningSessionRepository extends JpaRepository<PlanningSession, UUID> {

    Optional<PlanningSession> findTopByProjectIdOrderByCreatedAtDesc(UUID projectId);

    Optional<PlanningSession> findByPlanningSessionIdAndProjectId(UUID planningSessionId, UUID projectId);
}
