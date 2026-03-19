package com.java.bukae.project.repository;

import com.java.bukae.project.entity.ProjectView;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ProjectViewRepository extends JpaRepository<ProjectView, UUID> {
}
