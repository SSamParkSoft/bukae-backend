package com.java.bukae.project.repository;

import com.java.bukae.project.entity.PlanningMessage;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface PlanningMessageRepository extends JpaRepository<PlanningMessage, UUID> {

    List<PlanningMessage> findByPlanningSessionIdOrderByCreatedAtAsc(UUID planningSessionId);
}
