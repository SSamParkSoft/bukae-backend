package com.java.bukae.project.repository;

import com.java.bukae.project.entity.BenchmarkAnalysisView;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface BenchmarkAnalysisViewRepository extends JpaRepository<BenchmarkAnalysisView, UUID> {
}
