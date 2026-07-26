package com.java.bukae.project.repository;

import com.java.bukae.project.entity.Project;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class ProjectRetentionPurgeRepository {

    private final EntityManager entityManager;

    public List<Project> findDueForUpdateSkipLocked(
            LocalDateTime now,
            LocalDateTime staleBefore,
            int batchSize
    ) {
        return entityManager.createNativeQuery("""
                        SELECT p.*
                          FROM public.projects p
                         WHERE (
                                   (
                                       p.retention_status IN ('ACTIVE', 'PURGE_FAILED')
                                       AND p.retention_expires_at <= :now
                                       AND p.retention_purge_attempts < 10
                                       AND (
                                           p.retention_purge_next_attempt_at IS NULL
                                           OR p.retention_purge_next_attempt_at <= :now
                                       )
                                   )
                                   OR (
                                       p.retention_status = 'PURGING'
                                       AND p.retention_purge_claimed_at IS NOT NULL
                                       AND p.retention_purge_claimed_at < :staleBefore
                                   )
                               )
                         ORDER BY p.retention_expires_at NULLS LAST, p.project_id
                         LIMIT :batchSize
                         FOR UPDATE SKIP LOCKED
                        """, Project.class)
                .setParameter("now", now)
                .setParameter("staleBefore", staleBefore)
                .setParameter("batchSize", batchSize)
                .getResultList();
    }

    public Optional<Project> findByIdForUpdate(UUID projectId) {
        return Optional.ofNullable(entityManager.find(Project.class, projectId, LockModeType.PESSIMISTIC_WRITE));
    }

    public void flush() {
        entityManager.flush();
    }
}
