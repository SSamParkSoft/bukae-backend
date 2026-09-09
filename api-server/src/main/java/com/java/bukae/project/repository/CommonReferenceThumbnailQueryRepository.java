package com.java.bukae.project.repository;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface CommonReferenceThumbnailQueryRepository {

    @Query(value = """
            select l.common_analysis_id as commonAnalysisId,
                   l.ordinal as ordinal,
                   l.leaf_source_id as leafSourceId,
                   ra.platform as platform,
                   ra.origin_type as originType,
                   ra.origin_project_id as originProjectId,
                   ra.reference_analysis_id as referenceAnalysisId,
                   ra.source_url as sourceUrl,
                   ra.platform_video_id as platformVideoId,
                   ra.thumbnail_storage_key as referenceThumbnailStorageKey,
                   p.retention_display_thumbnail_storage_key as projectThumbnailStorageKey
            from common_reference_analysis_lineage l
            join common_reference_analyses c on c.common_analysis_id = l.common_analysis_id
                and c.user_id = :userId
            join reference_analyses ra on ra.source_id = l.leaf_source_id
                and ra.user_id = :userId
            left join projects p on p.project_id = ra.origin_project_id
                and p.user_id = :userId
            where l.common_analysis_id = :commonAnalysisId
            order by l.ordinal asc
            """, nativeQuery = true)
    List<CommonReferenceThumbnailRowProjection> findOrderedRows(
            @Param("userId") UUID userId,
            @Param("commonAnalysisId") UUID commonAnalysisId
    );

    @Query(value = """
            select l.common_analysis_id as commonAnalysisId,
                   l.ordinal as ordinal,
                   l.leaf_source_id as leafSourceId,
                   ra.platform as platform,
                   ra.origin_type as originType,
                   ra.origin_project_id as originProjectId,
                   ra.reference_analysis_id as referenceAnalysisId,
                   ra.source_url as sourceUrl,
                   ra.platform_video_id as platformVideoId,
                   ra.thumbnail_storage_key as referenceThumbnailStorageKey,
                   p.retention_display_thumbnail_storage_key as projectThumbnailStorageKey
            from common_reference_analysis_lineage l
            join common_reference_analyses c on c.common_analysis_id = l.common_analysis_id
                and c.user_id = :userId
            join reference_analyses ra on ra.source_id = l.leaf_source_id
                and ra.user_id = :userId
                and (c.contract_version IS DISTINCT FROM 'reference-ideation.v1'
                     or (c.contract_version = 'reference-ideation.v1'
                         and l.selected_item_type = 'REFERENCE'
                         and ra.reference_analysis_id = l.selected_item_id))
            left join projects p on p.project_id = ra.origin_project_id
                and p.user_id = :userId
            where l.common_analysis_id in (:commonAnalysisIds)
            order by l.common_analysis_id asc, l.ordinal asc
            """, nativeQuery = true)
    List<CommonReferenceThumbnailRowProjection> findOrderedRowsForHistory(
            @Param("userId") UUID userId,
            @Param("commonAnalysisIds") List<UUID> commonAnalysisIds
    );
}
