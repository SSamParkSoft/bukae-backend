package com.java.bukae.project.repository;

import com.java.bukae.project.entity.BenchmarkTranscriptUnitTrace;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface BenchmarkTranscriptUnitTraceRepository extends JpaRepository<BenchmarkTranscriptUnitTrace, UUID> {

    Optional<BenchmarkTranscriptUnitTrace> findByBenchmarkAnalysisId(UUID benchmarkAnalysisId);
}
