package com.java.bukae.project.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.UUID;

public interface CombinedHistoryQueryRepository {

    @Query(value = """
            WITH reference_category_ids AS (
                SELECT rac.reference_analysis_id,
                       COALESCE(
                           array_agg(DISTINCT rac.category_id ORDER BY rac.category_id),
                           ARRAY[]::uuid[]
                       ) AS category_ids
                FROM reference_analysis_categories rac
                GROUP BY rac.reference_analysis_id
            ), combined AS (
                SELECT
                    'PROJECT' AS "itemType",
                    p.project_id AS "itemId",
                    p.retention_started_at AS "occurredAt",
                    p.project_id AS "projectId",
                    CAST(NULL AS uuid) AS "referenceAnalysisId",
                    CAST(NULL AS uuid) AS "sourceId",
                    CAST(NULL AS varchar) AS "referenceTitle",
                    CAST(NULL AS varchar) AS "referencePlatform",
                    CAST(NULL AS varchar) AS "referencePlatformVideoId",
                    CAST(NULL AS varchar) AS "referenceStatus",
                    CAST(NULL AS varchar) AS "referenceFailure",
                    CAST(NULL AS timestamp) AS "referenceCreatedAt",
                    CAST(NULL AS timestamp) AS "referenceUpdatedAt",
                    ARRAY[]::uuid[] AS "categoryIds"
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
                UNION ALL
                SELECT
                    'REFERENCE',
                    ra.reference_analysis_id,
                    ra.created_at,
                    CAST(NULL AS uuid) AS project_id,
                    ra.reference_analysis_id,
                    ra.source_id,
                    ra.title,
                    ra.platform,
                    ra.platform_video_id,
                    ra.status,
                    ra.failure,
                    ra.created_at,
                    ra.updated_at,
                    COALESCE(rci.category_ids, ARRAY[]::uuid[])
                FROM reference_analyses ra
                LEFT JOIN reference_category_ids rci
                  ON rci.reference_analysis_id = ra.reference_analysis_id
                WHERE ra.user_id = :userId
                  AND (CAST(:platform AS varchar) IS NULL
                       OR ra.platform = CAST(:platform AS varchar))
            )
            SELECT *
            FROM combined
            ORDER BY
                CASE WHEN :sort = 'NEWEST' THEN "occurredAt" END DESC NULLS LAST,
                CASE WHEN :sort = 'OLDEST' THEN "occurredAt" END ASC NULLS LAST,
                "itemType" ASC,
                "itemId" ASC
            """,
            countQuery = """
            WITH combined AS (
                SELECT p.project_id AS item_id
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
                UNION ALL
                SELECT ra.reference_analysis_id AS item_id
                FROM reference_analyses ra
                WHERE ra.user_id = :userId
                  AND (CAST(:platform AS varchar) IS NULL
                       OR ra.platform = CAST(:platform AS varchar))
            )
            SELECT COUNT(*)
            FROM combined
            """,
            nativeQuery = true)
    Page<CombinedHistoryRowProjection> findCombinedHistory(
            @Param("userId") UUID userId,
            @Param("platform") String platform,
            @Param("sort") String sort,
            @Param("enforcementEnabled") boolean enforcementEnabled,
            @Param("now") LocalDateTime now,
            Pageable pageable
    );
}
