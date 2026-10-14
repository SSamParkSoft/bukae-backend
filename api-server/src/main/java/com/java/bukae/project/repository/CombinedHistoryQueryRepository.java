package com.java.bukae.project.repository;

import org.springframework.data.domain.Slice;
import org.springframework.data.domain.SliceImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public interface CombinedHistoryQueryRepository {

    default Slice<CombinedHistoryRowProjection> findCombinedHistory(
            UUID userId,
            String platform,
            String sort,
            boolean enforcementEnabled,
            LocalDateTime now,
            Pageable pageable
    ) {
        return findCombinedHistory(userId, platform, sort, null, null, enforcementEnabled, now, pageable);
    }

    default Slice<CombinedHistoryRowProjection> findCombinedHistory(
            UUID userId,
            String platform,
            String sort,
            UUID categoryId,
            boolean enforcementEnabled,
            LocalDateTime now,
            Pageable pageable
    ) {
        return findCombinedHistory(userId, platform, sort, categoryId, null, enforcementEnabled, now, pageable);
    }

    default Slice<CombinedHistoryRowProjection> findCombinedHistory(
            UUID userId,
            String platform,
            String sort,
            UUID categoryId,
            String itemType,
            boolean enforcementEnabled,
            LocalDateTime now,
            Pageable pageable
    ) {
        List<CombinedHistoryRowProjection> rows = findCombinedHistoryPage(
                userId, platform, sort, categoryId, itemType, enforcementEnabled, now,
                pageable.isPaged() ? pageable.getPageSize() : null,
                pageable.isPaged() ? pageable.getOffset() : 0);
        return new SliceImpl<>(rows, pageable, pageable.isPaged() && !rows.isEmpty() && rows.getFirst().getHasNext());
    }

    // Eligibility selects keys first; only the visible page hydrates arrays and row metadata.
    String ELIGIBLE_HISTORY_KEYS = """
            WITH eligible_common_leaves AS NOT MATERIALIZED (
                SELECT cra.common_analysis_id, cra.created_at, cra.categories_customized,
                       ra.reference_analysis_id, ra.platform
                FROM common_reference_analyses cra
                JOIN common_reference_analysis_lineage lineage
                  ON lineage.common_analysis_id = cra.common_analysis_id
                JOIN reference_analyses ra
                  ON ra.source_id = lineage.leaf_source_id
                 AND ra.user_id = cra.user_id
                 AND (cra.contract_version = 'reference-common.v3'
                      OR (cra.contract_version = 'reference-ideation.v1'
                          AND lineage.selected_item_type = 'REFERENCE'
                          AND ra.reference_analysis_id = lineage.selected_item_id))
                WHERE cra.user_id = :userId
                  AND cra.history_visibility = 'VISIBLE'
                  AND cra.contract_version IN ('reference-common.v3', 'reference-ideation.v1')
                  AND ra.contract_version = 'reference_analysis.v3'
                  AND (
                        ra.status <> 'COMPLETED'
                        OR ra.result_payload ->> 'schemaVersion' = 'reference_analysis.v3'
                  )
            ), eligible_keys AS (
                SELECT 'PROJECT' AS "itemType", p.project_id AS "itemId", p.retention_started_at AS "occurredAt"
                FROM projects p
                WHERE p.user_id = :userId
                  AND p.history_visibility = 'VISIBLE'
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
                  AND (CAST(:categoryId AS uuid) IS NULL OR EXISTS (
                      SELECT 1 FROM project_reference_categories filter_category
                      WHERE filter_category.project_id = p.project_id
                        AND filter_category.category_id = CAST(:categoryId AS uuid)
                  ))
                  AND (CAST(:itemType AS varchar) IS NULL OR CAST(:itemType AS varchar) = 'PROJECT')
                UNION ALL
                SELECT 'REFERENCE', ra.reference_analysis_id, ra.created_at
                FROM reference_analyses ra
                WHERE ra.user_id = :userId
                  AND ra.history_visibility = 'VISIBLE'
                  AND ra.contract_version = 'reference_analysis.v3'
                  AND (
                        ra.status <> 'COMPLETED'
                        OR ra.result_payload ->> 'schemaVersion' = 'reference_analysis.v3'
                  )
                  AND (CAST(:platform AS varchar) IS NULL OR ra.platform = CAST(:platform AS varchar))
                  AND (CAST(:categoryId AS uuid) IS NULL OR EXISTS (
                      SELECT 1 FROM reference_analysis_categories filter_category
                      WHERE filter_category.reference_analysis_id = ra.reference_analysis_id
                        AND filter_category.category_id = CAST(:categoryId AS uuid)
                  ))
                  AND (CAST(:itemType AS varchar) IS NULL OR CAST(:itemType AS varchar) = 'REFERENCE')
                UNION ALL
                SELECT 'COMMON', cra.common_analysis_id, cra.created_at
                FROM common_reference_analyses cra
                WHERE CAST(:platform AS varchar) IS NULL
                  AND CAST(:categoryId AS uuid) IS NULL
                  AND cra.user_id = :userId
                  AND cra.history_visibility = 'VISIBLE'
                  AND cra.contract_version IN ('reference-common.v3', 'reference-ideation.v1')
                  AND (CAST(:itemType AS varchar) IS NULL OR CAST(:itemType AS varchar) = 'COMMON')
                  AND EXISTS (
                      SELECT 1
                      FROM common_reference_analysis_lineage lineage
                      JOIN reference_analyses ra
                        ON ra.source_id = lineage.leaf_source_id
                       AND ra.user_id = cra.user_id
                       AND (cra.contract_version = 'reference-common.v3'
                            OR (cra.contract_version = 'reference-ideation.v1'
                                AND lineage.selected_item_type = 'REFERENCE'
                                AND ra.reference_analysis_id = lineage.selected_item_id))
                      WHERE lineage.common_analysis_id = cra.common_analysis_id
                        AND ra.contract_version = 'reference_analysis.v3'
                        AND (ra.status <> 'COMPLETED'
                             OR ra.result_payload ->> 'schemaVersion' = 'reference_analysis.v3')
                  )
                UNION ALL
                SELECT 'COMMON', leaf.common_analysis_id, leaf.created_at
                FROM eligible_common_leaves leaf
                LEFT JOIN reference_analysis_categories derived_category
                  ON NOT leaf.categories_customized
                 AND derived_category.reference_analysis_id = leaf.reference_analysis_id
                 AND derived_category.category_id = CAST(:categoryId AS uuid)
                LEFT JOIN common_reference_analysis_categories customized_category
                  ON leaf.categories_customized
                 AND customized_category.common_analysis_id = leaf.common_analysis_id
                 AND customized_category.category_id = CAST(:categoryId AS uuid)
                WHERE (CAST(:platform AS varchar) IS NOT NULL OR CAST(:categoryId AS uuid) IS NOT NULL)
                  AND (CAST(:itemType AS varchar) IS NULL OR CAST(:itemType AS varchar) = 'COMMON')
                GROUP BY leaf.common_analysis_id, leaf.created_at
                HAVING (CAST(:platform AS varchar) IS NULL
                        OR bool_or(leaf.platform = CAST(:platform AS varchar)))
                   AND (CAST(:categoryId AS uuid) IS NULL
                        OR bool_or(derived_category.category_id IS NOT NULL
                                   OR customized_category.category_id IS NOT NULL))
            )
            """;

    @Query(value = ELIGIBLE_HISTORY_KEYS + """
            , candidate_keys AS MATERIALIZED (
                SELECT * FROM eligible_keys
                ORDER BY
                    CASE WHEN :sort = 'NEWEST' THEN "occurredAt" END DESC NULLS LAST,
                    CASE WHEN :sort = 'OLDEST' THEN "occurredAt" END ASC NULLS LAST,
                    "itemType" ASC,
                    "itemId" ASC
                LIMIT (CAST(:pageSize AS integer) + 1) OFFSET :pageOffset
            ), paged_keys AS MATERIALIZED (
                SELECT * FROM candidate_keys
                ORDER BY
                    CASE WHEN :sort = 'NEWEST' THEN "occurredAt" END DESC NULLS LAST,
                    CASE WHEN :sort = 'OLDEST' THEN "occurredAt" END ASC NULLS LAST,
                    "itemType" ASC,
                    "itemId" ASC
                LIMIT CAST(:pageSize AS integer)
            ), reference_category_ids AS (
                SELECT rac.reference_analysis_id,
                       array_agg(DISTINCT rac.category_id ORDER BY rac.category_id) AS category_ids
                FROM reference_analysis_categories rac
                JOIN paged_keys page ON page."itemType" = 'REFERENCE'
                                     AND page."itemId" = rac.reference_analysis_id
                GROUP BY rac.reference_analysis_id
            ), common_raw_leaves AS MATERIALIZED (
                SELECT cra.common_analysis_id,
                       cra.title,
                       cra.memo,
                       cra.categories_customized,
                       cra.status,
                       cra.failure,
                       cra.created_at,
                       cra.updated_at,
                       cra.contract_version,
                       lineage.ordinal AS ordinal,
                       lineage.leaf_source_id AS source_id,
                       ra.reference_analysis_id,
                       ra.platform,
                       ra.platform_video_id,
                       ra.source_url,
                       (ra.contract_version = 'reference_analysis.v3'
                        AND (ra.status <> 'COMPLETED'
                             OR ra.result_payload ->> 'schemaVersion' = 'reference_analysis.v3')) AS eligible_leaf
                FROM common_reference_analyses cra
                JOIN paged_keys page ON page."itemType" = 'COMMON'
                                     AND page."itemId" = cra.common_analysis_id
                JOIN common_reference_analysis_lineage lineage
                  ON lineage.common_analysis_id = cra.common_analysis_id
                JOIN reference_analyses ra
                  ON ra.source_id = lineage.leaf_source_id
                 AND ra.user_id = cra.user_id
                 AND (cra.contract_version IS DISTINCT FROM 'reference-ideation.v1'
                      OR (cra.contract_version = 'reference-ideation.v1'
                          AND lineage.selected_item_type = 'REFERENCE'
                          AND ra.reference_analysis_id = lineage.selected_item_id))
                WHERE cra.user_id = :userId
                  AND cra.history_visibility = 'VISIBLE'
                  AND cra.contract_version IN ('reference-common.v3', 'reference-ideation.v1')
            ), common_leaf_base AS (
                SELECT * FROM common_raw_leaves WHERE eligible_leaf
            ), common_presentation_aggregates AS (
                SELECT common_analysis_id,
                       array_agg(ordinal ORDER BY ordinal) AS ordinals,
                       array_agg(source_id ORDER BY ordinal) AS source_ids,
                       array_agg(reference_analysis_id ORDER BY ordinal) AS reference_analysis_ids,
                       array_agg(platform ORDER BY ordinal) AS platforms,
                       array_agg(platform_video_id ORDER BY ordinal) AS platform_video_ids,
                       array_agg(source_url ORDER BY ordinal) AS source_urls
                FROM common_raw_leaves
                GROUP BY common_analysis_id
            ), common_source_aggregates AS (
                SELECT common_analysis_id,
                       max(title) AS title,
                       max(memo) AS memo,
                       bool_or(categories_customized) AS categories_customized,
                       max(status) AS status,
                       max(failure) AS failure,
                       max(created_at) AS created_at,
                       max(updated_at) AS updated_at,
                       max(contract_version) AS contract_version,
                       array_agg(source_id ORDER BY ordinal) AS source_ids,
                       array_agg(reference_analysis_id ORDER BY ordinal) AS reference_analysis_ids,
                       array_agg(DISTINCT platform ORDER BY platform) AS platforms,
                       CAST(NULL AS varchar[]) AS thumbnail_storage_keys
                FROM common_leaf_base
                GROUP BY common_analysis_id
            ), common_derived_category_aggregates AS (
                SELECT leaf.common_analysis_id,
                       COALESCE(
                           array_agg(DISTINCT rac.category_id ORDER BY rac.category_id)
                               FILTER (WHERE rac.category_id IS NOT NULL),
                           ARRAY[]::uuid[]
                       ) AS category_ids
                FROM common_leaf_base leaf
                LEFT JOIN reference_analysis_categories rac
                  ON rac.reference_analysis_id = leaf.reference_analysis_id
                GROUP BY leaf.common_analysis_id
            ), common_custom_category_aggregates AS (
                SELECT cra.common_analysis_id,
                       COALESCE(
                           array_agg(DISTINCT crac.category_id ORDER BY crac.category_id)
                               FILTER (WHERE crac.category_id IS NOT NULL),
                           ARRAY[]::uuid[]
                       ) AS category_ids
                FROM common_reference_analyses cra
                JOIN paged_keys page ON page."itemType" = 'COMMON'
                                     AND page."itemId" = cra.common_analysis_id
                LEFT JOIN common_reference_analysis_categories crac
                  ON crac.common_analysis_id = cra.common_analysis_id
                WHERE cra.user_id = :userId
                  AND cra.history_visibility = 'VISIBLE'
                GROUP BY cra.common_analysis_id
            ), common_aggregates AS (
                SELECT source.common_analysis_id,
                       source.title,
                       source.memo,
                       source.status,
                       source.failure,
                       source.created_at,
                       source.updated_at,
                       source.contract_version,
                       source.source_ids,
                       source.reference_analysis_ids,
                       source.platforms,
                       source.thumbnail_storage_keys,
                       presentation.ordinals AS presentation_ordinals,
                       presentation.source_ids AS presentation_source_ids,
                       presentation.reference_analysis_ids AS presentation_reference_analysis_ids,
                       presentation.platforms AS presentation_platforms,
                       presentation.platform_video_ids AS presentation_platform_video_ids,
                       presentation.source_urls AS presentation_source_urls,
                       CASE WHEN source.categories_customized
                            THEN customized.category_ids
                            ELSE derived.category_ids
                       END AS category_ids
                FROM common_source_aggregates source
                JOIN common_presentation_aggregates presentation
                  ON presentation.common_analysis_id = source.common_analysis_id
                JOIN common_derived_category_aggregates derived
                  ON derived.common_analysis_id = source.common_analysis_id
                JOIN common_custom_category_aggregates customized
                  ON customized.common_analysis_id = source.common_analysis_id
            ), combined AS (
                SELECT
                    'PROJECT' AS "itemType",
                    p.project_id AS "itemId",
                    p.retention_started_at AS "occurredAt",
                    p.project_id AS "projectId",
                    CAST(NULL AS uuid) AS "referenceAnalysisId",
                    CAST(NULL AS uuid) AS "sourceId",
                    CAST(NULL AS varchar) AS "referenceTitle",
                    CAST(NULL AS varchar) AS "referenceMemo",
                    CAST(NULL AS varchar) AS "referencePlatform",
                    CAST(NULL AS varchar) AS "referencePlatformVideoId",
                    CAST(NULL AS varchar) AS "referenceThumbnailStorageKey",
                    CAST(NULL AS varchar) AS "referenceStatus",
                    CAST(NULL AS varchar) AS "referenceFailure",
                    CAST(NULL AS timestamp) AS "referenceCreatedAt",
                    CAST(NULL AS timestamp) AS "referenceUpdatedAt",
                    COALESCE((
                        SELECT array_agg(prc.category_id ORDER BY prc.category_id)
                        FROM project_reference_categories prc
                        WHERE prc.project_id = p.project_id
                    ), ARRAY[]::uuid[]) AS "categoryIds",
                    CAST(NULL AS uuid) AS "commonAnalysisId",
                    CAST(NULL AS uuid[]) AS "commonSourceIds",
                    CAST(NULL AS uuid[]) AS "commonReferenceAnalysisIds",
                    CAST(NULL AS varchar[]) AS "commonPlatforms",
                    CAST(NULL AS varchar[]) AS "commonThumbnailStorageKeys",
                    CAST(NULL AS varchar) AS "commonTitle",
                    CAST(NULL AS varchar) AS "commonMemo",
                    CAST(NULL AS varchar) AS "commonStatus",
                    CAST(NULL AS varchar) AS "commonFailure",
                    CAST(NULL AS timestamp) AS "commonCreatedAt",
                    CAST(NULL AS timestamp) AS "commonUpdatedAt",
                    CAST(NULL AS uuid[]) AS "commonCategoryIds",
                    CAST(NULL AS varchar) AS "commonContractVersion",
                    CAST(NULL AS integer[]) AS "commonPresentationOrdinals",
                    CAST(NULL AS uuid[]) AS "commonPresentationSourceIds",
                    CAST(NULL AS uuid[]) AS "commonPresentationReferenceAnalysisIds",
                    CAST(NULL AS varchar[]) AS "commonPresentationPlatforms",
                    CAST(NULL AS varchar[]) AS "commonPresentationPlatformVideoIds",
                    CAST(NULL AS varchar[]) AS "commonPresentationSourceUrls"
                FROM projects p
                JOIN paged_keys page ON page."itemType" = 'PROJECT' AND page."itemId" = p.project_id
                WHERE p.user_id = :userId
                  AND p.history_visibility = 'VISIBLE'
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
                  AND (CAST(:categoryId AS uuid) IS NULL OR EXISTS (
                      SELECT 1 FROM project_reference_categories filter_category
                      WHERE filter_category.project_id = p.project_id
                        AND filter_category.category_id = CAST(:categoryId AS uuid)
                  ))
                  AND (CAST(:itemType AS varchar) IS NULL OR CAST(:itemType AS varchar) = 'PROJECT')
                UNION ALL
                SELECT
                    'REFERENCE',
                    ra.reference_analysis_id,
                    ra.created_at,
                    CAST(NULL AS uuid),
                    ra.reference_analysis_id,
                    ra.source_id,
                    ra.title,
                    ra.memo,
                    ra.platform,
                    ra.platform_video_id,
                    ra.thumbnail_storage_key,
                    ra.status,
                    ra.failure,
                    ra.created_at,
                    ra.updated_at,
                    COALESCE(rci.category_ids, ARRAY[]::uuid[]),
                    CAST(NULL AS uuid),
                    CAST(NULL AS uuid[]),
                    CAST(NULL AS uuid[]),
                    CAST(NULL AS varchar[]),
                    CAST(NULL AS varchar[]),
                    CAST(NULL AS varchar),
                    CAST(NULL AS varchar),
                    CAST(NULL AS varchar),
                    CAST(NULL AS varchar),
                    CAST(NULL AS timestamp),
                    CAST(NULL AS timestamp),
                    CAST(NULL AS uuid[]),
                    CAST(NULL AS varchar),
                    CAST(NULL AS integer[]),
                    CAST(NULL AS uuid[]),
                    CAST(NULL AS uuid[]),
                    CAST(NULL AS varchar[]),
                    CAST(NULL AS varchar[]),
                    CAST(NULL AS varchar[])
                FROM reference_analyses ra
                JOIN paged_keys page ON page."itemType" = 'REFERENCE' AND page."itemId" = ra.reference_analysis_id
                LEFT JOIN reference_category_ids rci
                  ON rci.reference_analysis_id = ra.reference_analysis_id
                WHERE ra.user_id = :userId
                  AND ra.history_visibility = 'VISIBLE'
                  AND ra.contract_version = 'reference_analysis.v3'
                  AND (
                        ra.status <> 'COMPLETED'
                        OR ra.result_payload ->> 'schemaVersion' = 'reference_analysis.v3'
                  )
                  AND (CAST(:platform AS varchar) IS NULL
                       OR ra.platform = CAST(:platform AS varchar))
                  AND (CAST(:categoryId AS uuid) IS NULL
                       OR EXISTS (
                           SELECT 1
                           FROM reference_analysis_categories filter_category
                           WHERE filter_category.reference_analysis_id = ra.reference_analysis_id
                             AND filter_category.category_id = CAST(:categoryId AS uuid)
                       ))
                  AND (CAST(:itemType AS varchar) IS NULL OR CAST(:itemType AS varchar) = 'REFERENCE')
                UNION ALL
                SELECT
                    'COMMON',
                    common.common_analysis_id,
                    common.created_at,
                    CAST(NULL AS uuid),
                    CAST(NULL AS uuid),
                    CAST(NULL AS uuid),
                    CAST(NULL AS varchar),
                    CAST(NULL AS varchar),
                    CAST(NULL AS varchar),
                    CAST(NULL AS varchar),
                    CAST(NULL AS varchar),
                    CAST(NULL AS varchar),
                    CAST(NULL AS varchar),
                    CAST(NULL AS timestamp),
                    CAST(NULL AS timestamp),
                    common.category_ids,
                    common.common_analysis_id,
                    common.source_ids,
                    common.reference_analysis_ids,
                    common.platforms,
                    common.thumbnail_storage_keys,
                    common.title,
                    common.memo,
                    common.status,
                    common.failure,
                    common.created_at,
                    common.updated_at,
                    common.category_ids,
                    common.contract_version,
                    common.presentation_ordinals,
                    common.presentation_source_ids,
                    common.presentation_reference_analysis_ids,
                    common.presentation_platforms,
                    common.presentation_platform_video_ids,
                    common.presentation_source_urls
                FROM common_aggregates common
                WHERE (CAST(:platform AS varchar) IS NULL
                       OR CAST(:platform AS varchar) = ANY(common.platforms))
                  AND (CAST(:categoryId AS uuid) IS NULL
                       OR CAST(:categoryId AS uuid) = ANY(common.category_ids))
                  AND (CAST(:itemType AS varchar) IS NULL OR CAST(:itemType AS varchar) = 'COMMON')
            )
            SELECT combined.*,
                   EXISTS (SELECT 1 FROM candidate_keys OFFSET CAST(:pageSize AS integer)) AS "hasNext"
            FROM combined
            ORDER BY
                CASE WHEN :sort = 'NEWEST' THEN "occurredAt" END DESC NULLS LAST,
                CASE WHEN :sort = 'OLDEST' THEN "occurredAt" END ASC NULLS LAST,
                "itemType" ASC,
                "itemId" ASC
            """, nativeQuery = true)
    List<CombinedHistoryRowProjection> findCombinedHistoryPage(
            @Param("userId") UUID userId,
            @Param("platform") String platform,
            @Param("sort") String sort,
            @Param("categoryId") UUID categoryId,
            @Param("itemType") String itemType,
            @Param("enforcementEnabled") boolean enforcementEnabled,
            @Param("now") LocalDateTime now,
            @Param("pageSize") Integer pageSize,
            @Param("pageOffset") long pageOffset
    );

}
