package com.java.bukae.project.repository;

import com.java.bukae.project.entity.BenchmarkSubmission;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface BenchmarkSubmissionRepository extends JpaRepository<BenchmarkSubmission, UUID> {

    Optional<BenchmarkSubmission> findTopByProjectIdOrderBySubmittedAtDesc(UUID projectId);

    Optional<BenchmarkSubmission> findByBenchmarkSubmissionIdAndProjectId(UUID benchmarkSubmissionId, UUID projectId);
}
