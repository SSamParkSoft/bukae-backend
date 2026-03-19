package com.java.bukae.project.repository;

import com.java.bukae.project.entity.ProjectEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ProjectEventRepository extends JpaRepository<ProjectEvent, Long> {

    List<ProjectEvent> findByProjectIdOrderByCreatedAtDesc(UUID projectId);
}
