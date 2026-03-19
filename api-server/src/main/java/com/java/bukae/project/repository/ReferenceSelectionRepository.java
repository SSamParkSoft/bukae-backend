package com.java.bukae.project.repository;

import com.java.bukae.project.entity.ReferenceSelection;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface ReferenceSelectionRepository extends JpaRepository<ReferenceSelection, UUID> {

    Optional<ReferenceSelection> findTopByProjectIdOrderByCreatedAtDesc(UUID projectId);
}
