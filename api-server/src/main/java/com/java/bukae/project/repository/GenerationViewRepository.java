package com.java.bukae.project.repository;

import com.java.bukae.project.entity.GenerationView;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface GenerationViewRepository extends JpaRepository<GenerationView, UUID> {
}
