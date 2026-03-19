package com.java.bukae.project.repository;

import com.java.bukae.project.entity.PlanningView;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface PlanningViewRepository extends JpaRepository<PlanningView, UUID> {
}
