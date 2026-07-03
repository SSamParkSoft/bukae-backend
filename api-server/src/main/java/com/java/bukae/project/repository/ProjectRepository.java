package com.java.bukae.project.repository;

import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProjectRepository extends JpaRepository<Project, UUID> {

    Optional<Project> findByProjectIdAndUserId(UUID projectId, UUID userId);

    List<Project> findTop20ByUserIdOrderByUpdatedAtDesc(UUID userId);

    List<Project> findTop20ByUserIdAndStatusOrderByUpdatedAtDesc(UUID userId, ProjectStatus status);

    Page<Project> findByUserIdAndStatusOrderByUpdatedAtDesc(UUID userId, ProjectStatus status, Pageable pageable);
}
