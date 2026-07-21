package com.java.bukae.project.repository;

import com.java.bukae.project.entity.BenchmarkSubmission;
import com.java.bukae.project.entity.BenchmarkSubmissionStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

import java.util.Optional;
import java.util.List;
import java.util.UUID;

public interface BenchmarkSubmissionRepository extends JpaRepository<BenchmarkSubmission, UUID> {

    Optional<BenchmarkSubmission> findTopByProjectIdOrderBySubmittedAtDesc(UUID projectId);

    Optional<BenchmarkSubmission> findByBenchmarkSubmissionIdAndProjectId(UUID benchmarkSubmissionId, UUID projectId);

    List<BenchmarkSubmission> findByProjectIdAndStatusOrderBySubmittedAtDesc(
            UUID projectId,
            BenchmarkSubmissionStatus status
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<BenchmarkSubmission> findForUpdateByBenchmarkSubmissionIdAndProjectId(UUID benchmarkSubmissionId, UUID projectId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query(value = "select * from benchmark_submissions where project_id = :projectId order by submitted_at desc limit 1 for update", nativeQuery = true)
    Optional<BenchmarkSubmission> findLatestByProjectIdForUpdate(@Param("projectId") UUID projectId);
}
