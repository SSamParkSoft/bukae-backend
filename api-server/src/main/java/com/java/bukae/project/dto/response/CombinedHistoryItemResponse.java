package com.java.bukae.project.dto.response;

import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import com.java.bukae.project.entity.ReferenceFailure;
import com.java.bukae.project.dto.response.CommonReferenceAnalysisSelectedReferencesResponse.CommonSelectedReferenceEmbed;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public record CombinedHistoryItemResponse(
        ItemType itemType,
        UUID itemId,
        String status,
        LocalDateTime occurredAt,
        ProjectHistoryItemResponse project,
        ReferenceHistory reference,
        CommonHistory common
) {

    public CombinedHistoryItemResponse(
            ItemType itemType,
            UUID itemId,
            String status,
            LocalDateTime occurredAt,
            ProjectHistoryItemResponse project,
            ReferenceHistory reference
    ) {
        this(itemType, itemId, status, occurredAt, project, reference, null);
    }

    public enum ItemType {
        PROJECT,
        REFERENCE,
        COMMON
    }

    public record ReferenceHistory(
            UUID referenceAnalysisId,
            UUID sourceId,
            String title,
            String memo,
            String platform,
            String platformVideoId,
            String thumbnailUrl,
            ReferenceAnalysisStatus status,
            ReferenceFailure failure,
            LocalDateTime createdAt,
            LocalDateTime updatedAt,
            List<UUID> categoryIds,
            @JsonInclude(JsonInclude.Include.NON_NULL) ReferenceSourceMetadataSummary sourceMetadata
    ) {
        public ReferenceHistory(
                UUID referenceAnalysisId, UUID sourceId, String title, String memo, String platform,
                String platformVideoId, String thumbnailUrl, ReferenceAnalysisStatus status, ReferenceFailure failure,
                LocalDateTime createdAt, LocalDateTime updatedAt, List<UUID> categoryIds
        ) {
            this(referenceAnalysisId, sourceId, title, memo, platform, platformVideoId, thumbnailUrl, status, failure,
                    createdAt, updatedAt, categoryIds, null);
        }

        public ReferenceHistory(
                UUID referenceAnalysisId,
                UUID sourceId,
                String title,
                String platform,
                String platformVideoId,
                ReferenceAnalysisStatus status,
                ReferenceFailure failure,
                LocalDateTime createdAt,
                LocalDateTime updatedAt,
                List<UUID> categoryIds
        ) {
            this(referenceAnalysisId, sourceId, title, null, platform, platformVideoId, null, status, failure,
                    createdAt, updatedAt, categoryIds);
        }
    }

    public record CommonHistory(
            UUID commonAnalysisId,
            String title,
            List<UUID> sourceIds,
            List<UUID> referenceAnalysisIds,
            List<UUID> categoryIds,
            List<String> platforms,
            com.java.bukae.project.entity.CommonReferenceAnalysisStatus status,
            ReferenceFailure failure,
            LocalDateTime createdAt,
            LocalDateTime updatedAt,
            List<CommonThumbnailSlot> thumbnailMosaic,
            List<CommonSelectedReferenceEmbed> selectedReferences,
            @JsonInclude(JsonInclude.Include.NON_NULL) String contractVersion,
            @JsonInclude(JsonInclude.Include.NON_NULL) String memo
    ) {
        public CommonHistory(
                UUID commonAnalysisId, String title, List<UUID> sourceIds, List<UUID> referenceAnalysisIds,
                List<UUID> categoryIds, List<String> platforms,
                com.java.bukae.project.entity.CommonReferenceAnalysisStatus status, ReferenceFailure failure,
                LocalDateTime createdAt, LocalDateTime updatedAt, List<CommonThumbnailSlot> thumbnailMosaic
        ) {
            this(commonAnalysisId, title, sourceIds, referenceAnalysisIds, categoryIds, platforms, status, failure,
                    createdAt, updatedAt, thumbnailMosaic, null, null, null);
        }

        public CommonHistory(
                UUID commonAnalysisId, String title, List<UUID> sourceIds, List<UUID> referenceAnalysisIds,
                List<UUID> categoryIds, List<String> platforms,
                com.java.bukae.project.entity.CommonReferenceAnalysisStatus status, ReferenceFailure failure,
                LocalDateTime createdAt, LocalDateTime updatedAt, List<CommonThumbnailSlot> thumbnailMosaic,
                List<CommonSelectedReferenceEmbed> selectedReferences
        ) {
            this(commonAnalysisId, title, sourceIds, referenceAnalysisIds, categoryIds, platforms, status, failure,
                    createdAt, updatedAt, thumbnailMosaic, selectedReferences, null, null);
        }

        public CommonHistory(
                UUID commonAnalysisId, String title, List<UUID> sourceIds, List<UUID> referenceAnalysisIds,
                List<UUID> categoryIds, List<String> platforms,
                com.java.bukae.project.entity.CommonReferenceAnalysisStatus status, ReferenceFailure failure,
                LocalDateTime createdAt, LocalDateTime updatedAt, List<CommonThumbnailSlot> thumbnailMosaic,
                List<CommonSelectedReferenceEmbed> selectedReferences, String contractVersion
        ) {
            this(commonAnalysisId, title, sourceIds, referenceAnalysisIds, categoryIds, platforms, status, failure,
                    createdAt, updatedAt, thumbnailMosaic, selectedReferences, contractVersion, null);
        }
    }

    public record CommonThumbnailSlot(
            UUID sourceId,
            String platform,
            String thumbnailUrl
    ) {
    }
}
