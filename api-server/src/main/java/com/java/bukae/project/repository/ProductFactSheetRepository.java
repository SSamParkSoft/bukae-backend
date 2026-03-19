package com.java.bukae.project.repository;

import com.java.bukae.project.entity.ProductFactSheet;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface ProductFactSheetRepository extends JpaRepository<ProductFactSheet, UUID> {

    Optional<ProductFactSheet> findTopByProjectIdOrderByCreatedAtDesc(UUID projectId);
}
