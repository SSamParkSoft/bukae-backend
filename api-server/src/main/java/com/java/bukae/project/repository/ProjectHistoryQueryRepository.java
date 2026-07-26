package com.java.bukae.project.repository;

import com.java.bukae.project.entity.Project;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.UUID;

public interface ProjectHistoryQueryRepository {

    @Query(value = """
            SELECT p.*
            FROM projects p
            LEFT JOIN benchmark_analyses ba
              ON ba.benchmark_analysis_id = p.retention_analysis_id
             AND ba.project_id = p.project_id
            LEFT JOIN benchmark_submissions bs
              ON bs.benchmark_submission_id = ba.benchmark_submission_id
             AND bs.project_id = p.project_id
            LEFT JOIN LATERAL (
                SELECT legacy_ba.completed_at, legacy_bs.platform_type
                FROM benchmark_analyses legacy_ba
                JOIN benchmark_submissions legacy_bs
                  ON legacy_bs.benchmark_submission_id = legacy_ba.benchmark_submission_id
                 AND legacy_bs.project_id = legacy_ba.project_id
                WHERE p.retention_analysis_id IS NULL
                  AND legacy_ba.project_id = p.project_id
                  AND legacy_ba.status = 'COMPLETED'
                ORDER BY legacy_ba.completed_at DESC NULLS LAST, legacy_ba.benchmark_analysis_id DESC
                LIMIT 1
            ) legacy ON TRUE
            WHERE p.user_id = :userId
              AND p.status = 'COMPLETED'
              AND COALESCE(bs.platform_type, legacy.platform_type) IN ('INSTAGRAM', 'YOUTUBE', 'TIKTOK')
              AND (
                    :enforcementEnabled = false
                    OR (p.retention_status = 'ACTIVE' AND p.retention_expires_at > :now)
              )
              AND (CAST(:platform AS varchar) IS NULL
                   OR COALESCE(bs.platform_type, legacy.platform_type) = CAST(:platform AS varchar))
            ORDER BY
              CASE WHEN :sort = 'NEWEST' THEN COALESCE(p.retention_started_at, legacy.completed_at) END DESC NULLS LAST,
              CASE WHEN :sort = 'OLDEST' THEN COALESCE(p.retention_started_at, legacy.completed_at) END ASC NULLS LAST,
              CASE WHEN :sort = 'NEWEST' THEN p.project_id END DESC,
              CASE WHEN :sort = 'OLDEST' THEN p.project_id END ASC
            """,
            countQuery = """
            SELECT count(*)
            FROM projects p
            LEFT JOIN benchmark_analyses ba
              ON ba.benchmark_analysis_id = p.retention_analysis_id
             AND ba.project_id = p.project_id
            LEFT JOIN benchmark_submissions bs
              ON bs.benchmark_submission_id = ba.benchmark_submission_id
             AND bs.project_id = p.project_id
            LEFT JOIN LATERAL (
                SELECT legacy_ba.completed_at, legacy_bs.platform_type
                FROM benchmark_analyses legacy_ba
                JOIN benchmark_submissions legacy_bs
                  ON legacy_bs.benchmark_submission_id = legacy_ba.benchmark_submission_id
                 AND legacy_bs.project_id = legacy_ba.project_id
                WHERE p.retention_analysis_id IS NULL
                  AND legacy_ba.project_id = p.project_id
                  AND legacy_ba.status = 'COMPLETED'
                ORDER BY legacy_ba.completed_at DESC NULLS LAST, legacy_ba.benchmark_analysis_id DESC
                LIMIT 1
            ) legacy ON TRUE
            WHERE p.user_id = :userId
              AND p.status = 'COMPLETED'
              AND COALESCE(bs.platform_type, legacy.platform_type) IN ('INSTAGRAM', 'YOUTUBE', 'TIKTOK')
              AND (
                    :enforcementEnabled = false
                    OR (p.retention_status = 'ACTIVE' AND p.retention_expires_at > :now)
              )
              AND (CAST(:platform AS varchar) IS NULL
                   OR COALESCE(bs.platform_type, legacy.platform_type) = CAST(:platform AS varchar))
            """,
            nativeQuery = true)
    Page<Project> findCompletedHistory(
            @Param("userId") UUID userId,
            @Param("platform") String platform,
            @Param("sort") String sort,
            @Param("enforcementEnabled") boolean enforcementEnabled,
            @Param("now") LocalDateTime now,
            Pageable pageable
    );
}
