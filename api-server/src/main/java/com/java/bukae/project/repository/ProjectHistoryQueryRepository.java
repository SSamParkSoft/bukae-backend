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
            WHERE p.user_id = :userId
              AND p.status = 'COMPLETED'
              AND p.retention_status IN ('ACTIVE', 'LEGACY_EXEMPT')
              AND p.retention_source_generation_request_id IS NOT NULL
              AND p.retention_started_at IS NOT NULL
              AND (
                    :enforcementEnabled = false
                    OR p.retention_status = 'LEGACY_EXEMPT'
                    OR (p.retention_status = 'ACTIVE' AND p.retention_expires_at > :now)
              )
              AND (CAST(:platform AS varchar) IS NULL
                   OR (p.retention_status = 'ACTIVE'
                       AND p.retention_platform_type = CAST(:platform AS varchar)))
            ORDER BY
              CASE WHEN :sort = 'NEWEST' THEN p.retention_started_at END DESC NULLS LAST,
              CASE WHEN :sort = 'OLDEST' THEN p.retention_started_at END ASC NULLS LAST,
              CASE WHEN :sort = 'NEWEST' THEN p.project_id END DESC,
              CASE WHEN :sort = 'OLDEST' THEN p.project_id END ASC
            """,
            countQuery = """
            SELECT count(*)
            FROM projects p
            WHERE p.user_id = :userId
              AND p.status = 'COMPLETED'
              AND p.retention_status IN ('ACTIVE', 'LEGACY_EXEMPT')
              AND p.retention_source_generation_request_id IS NOT NULL
              AND p.retention_started_at IS NOT NULL
              AND (
                    :enforcementEnabled = false
                    OR p.retention_status = 'LEGACY_EXEMPT'
                    OR (p.retention_status = 'ACTIVE' AND p.retention_expires_at > :now)
              )
              AND (CAST(:platform AS varchar) IS NULL
                   OR (p.retention_status = 'ACTIVE'
                       AND p.retention_platform_type = CAST(:platform AS varchar)))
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
