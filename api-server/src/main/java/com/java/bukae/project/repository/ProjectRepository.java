package com.java.bukae.project.repository;

import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProjectRepository extends JpaRepository<Project, UUID>, ProjectHistoryQueryRepository, CombinedHistoryQueryRepository {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Project p where p.projectId = :projectId")
    Optional<Project> findByIdForUpdate(@Param("projectId") UUID projectId);

    Optional<Project> findByProjectIdAndUserId(UUID projectId, UUID userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Project p where p.projectId = :projectId and p.userId = :userId")
    Optional<Project> findByProjectIdAndUserIdForUpdate(
            @Param("projectId") UUID projectId,
            @Param("userId") UUID userId
    );

    @Query("select p.projectId from Project p where p.userId = :userId")
    List<UUID> findIdsByUserId(@Param("userId") UUID userId);

    @Query("select p.userId from Project p where p.projectId = :projectId")
    Optional<UUID> findUserIdByProjectId(@Param("projectId") UUID projectId);

    boolean existsByUserIdAndStatusNotIn(UUID userId, java.util.Collection<ProjectStatus> terminalStatuses);

    List<Project> findTop20ByUserIdOrderByUpdatedAtDesc(UUID userId);

    List<Project> findTop20ByUserIdAndStatusOrderByUpdatedAtDesc(UUID userId, ProjectStatus status);

    Page<Project> findByUserIdAndStatusOrderByUpdatedAtDesc(UUID userId, ProjectStatus status, Pageable pageable);
}
