package com.java.bukae.project.repository;

import com.java.bukae.project.entity.BenchmarkAnalysis;
import com.java.bukae.project.entity.BenchmarkAnalysisStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface BenchmarkAnalysisRepository extends JpaRepository<BenchmarkAnalysis, UUID> {

    Optional<BenchmarkAnalysis> findByBenchmarkAnalysisIdAndProjectId(
            UUID benchmarkAnalysisId,
            UUID projectId
    );

    Optional<BenchmarkAnalysis> findTopByProjectIdAndStatusOrderByCompletedAtDesc(
            UUID projectId,
            BenchmarkAnalysisStatus status
    );

    Optional<BenchmarkAnalysis> findTopByProjectIdAndBenchmarkSubmissionIdAndStatusOrderByCompletedAtDesc(
            UUID projectId,
            UUID benchmarkSubmissionId,
            BenchmarkAnalysisStatus status
    );

}
