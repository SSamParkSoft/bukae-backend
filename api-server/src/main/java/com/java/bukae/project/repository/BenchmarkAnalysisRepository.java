package com.java.bukae.project.repository;

import com.java.bukae.project.entity.BenchmarkAnalysis;
import com.java.bukae.project.entity.BenchmarkAnalysisStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BenchmarkAnalysisRepository extends JpaRepository<BenchmarkAnalysis, UUID> {

    Optional<BenchmarkAnalysis> findTopByProjectIdOrderByCreatedAtDesc(UUID projectId);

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

    @Query("""
            select analysis
            from BenchmarkAnalysis analysis
            join BenchmarkSubmission submission
              on submission.benchmarkSubmissionId = analysis.benchmarkSubmissionId
            where submission.normalizedSourceUrl = :normalizedSourceUrl
              and analysis.status = :status
              and analysis.analysisVersion = :analysisVersion
              and analysis.completedAt >= :completedAfter
            order by analysis.completedAt desc
            """)
    List<BenchmarkAnalysis> findReusableAnalysesByCacheKey(
            @Param("normalizedSourceUrl") String normalizedSourceUrl,
            @Param("status") BenchmarkAnalysisStatus status,
            @Param("analysisVersion") String analysisVersion,
            @Param("completedAfter") LocalDateTime completedAfter,
            Pageable pageable
    );
}
