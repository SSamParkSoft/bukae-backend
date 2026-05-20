package com.java.bukae.project.repository;

import com.java.bukae.project.entity.PlanningSession;
import com.java.bukae.project.entity.PlanningStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface PlanningSessionRepository extends JpaRepository<PlanningSession, UUID> {

    Optional<PlanningSession> findTopByProjectIdOrderByCreatedAtDesc(UUID projectId);

    Optional<PlanningSession> findByPlanningSessionIdAndProjectId(UUID planningSessionId, UUID projectId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update PlanningSession session
               set session.turnCount = coalesce(session.turnCount, 0) + 1
             where session.planningSessionId = :planningSessionId
            """)
    int incrementTurnCount(@Param("planningSessionId") UUID planningSessionId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update PlanningSession session
               set session.turnCount = coalesce(session.turnCount, 0) + 1,
                   session.planningMode = :planningMode,
                   session.status = :status,
                   session.latestSummary = :latestSummary,
                   session.completedAt = null
             where session.planningSessionId = :planningSessionId
               and session.status = :expectedStatus
            """)
    int markWorkspaceEnteredIfWaitingForUser(
            @Param("planningSessionId") UUID planningSessionId,
            @Param("planningMode") String planningMode,
            @Param("status") PlanningStatus status,
            @Param("latestSummary") String latestSummary,
            @Param("expectedStatus") PlanningStatus expectedStatus
    );
}
