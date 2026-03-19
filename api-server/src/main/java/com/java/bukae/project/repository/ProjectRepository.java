package com.java.bukae.project.repository;

import com.java.bukae.project.entity.Project;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface ProjectRepository extends JpaRepository<Project, UUID> {

    Optional<Project> findByProjectIdAndUserId(UUID projectId, UUID userId);
}
