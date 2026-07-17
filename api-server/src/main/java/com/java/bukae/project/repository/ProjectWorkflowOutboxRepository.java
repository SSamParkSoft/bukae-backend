package com.java.bukae.project.repository;

import com.java.bukae.project.entity.ProjectWorkflowOutbox;
import com.java.bukae.project.entity.ProjectWorkflowOutboxStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProjectWorkflowOutboxRepository extends JpaRepository<ProjectWorkflowOutbox, UUID> {

    @Query(value = """
            SELECT EXISTS (
                SELECT 1
                FROM project_workflow_outbox outbox
                JOIN projects project ON project.project_id = outbox.project_id
                WHERE project.user_id = :userId
                  AND outbox.status = 'DISPATCHING'
            )
            """, nativeQuery = true)
    boolean existsDispatchingByUserId(@Param("userId") UUID userId);

    @Modifying(flushAutomatically = true)
    @Query(value = """
            UPDATE project_workflow_outbox outbox
               SET status = 'DEAD_LETTERED',
                   last_error = :reason,
                   updated_at = CURRENT_TIMESTAMP
             WHERE outbox.status IN ('PENDING', 'FAILED')
               AND EXISTS (
                   SELECT 1 FROM projects project
                    WHERE project.project_id = outbox.project_id
                      AND project.user_id = :userId
               )
            """, nativeQuery = true)
    int deadLetterPendingOrFailedByUserId(@Param("userId") UUID userId, @Param("reason") String reason);

    Optional<ProjectWorkflowOutbox> findByDedupeKey(String dedupeKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select outbox from ProjectWorkflowOutbox outbox where outbox.outboxId = :outboxId")
    Optional<ProjectWorkflowOutbox> findByIdForUpdate(@Param("outboxId") UUID outboxId);

    List<ProjectWorkflowOutbox> findTop20ByStatusInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
            Collection<ProjectWorkflowOutboxStatus> statuses,
            LocalDateTime nextAttemptAt
    );

    List<ProjectWorkflowOutbox> findTop20ByStatusAndUpdatedAtLessThanEqualOrderByUpdatedAtAsc(
            ProjectWorkflowOutboxStatus status,
            LocalDateTime updatedAt
    );
}
