package com.java.bukae.project.service;

import com.java.bukae.project.dto.response.CommonReferenceAnalysisResponse;
import com.java.bukae.project.dto.response.CommonReferenceAnalysisSelectedReferencesResponse.CommonSelectedReferenceEmbed;
import com.java.bukae.project.repository.CommonReferenceThumbnailQueryRepository;
import com.java.bukae.project.repository.CommonReferenceThumbnailRowProjection;
import com.java.bukae.project.repository.CombinedHistoryRowProjection;
import com.java.bukae.project.entity.CommonReferenceAnalysisStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.net.URI;

@Service
@RequiredArgsConstructor
public class CommonReferenceThumbnailAssembler {

    private final CommonReferenceThumbnailQueryRepository queryRepository;

    public List<CommonReferenceAnalysisResponse.CommonThumbnailSlot> assemble(
            UUID userId,
            UUID commonAnalysisId,
            List<UUID> sourceIds,
            CommonReferenceAnalysisStatus status
    ) {
        return assembleCompleted(userId, commonAnalysisId, sourceIds, status).thumbnailMosaic();
    }

    public CompletedPresentation assembleCompleted(
            UUID userId, UUID commonAnalysisId, List<UUID> sourceIds, CommonReferenceAnalysisStatus status
    ) {
        if (status != CommonReferenceAnalysisStatus.COMPLETED) return new CompletedPresentation(List.of(), null);
        List<SourceRow> rows = queryRepository.findOrderedRows(userId, commonAnalysisId).stream()
                .map(SourceRow::from).toList();
        validateRows(sourceIds, rows);
        return new CompletedPresentation(toThumbnailSlots(rows), toSelectedReferences(rows));
    }

    /**
     * List-history availability boundary: legacy corruption degrades the individual card instead of the page.
     */
    public HistoryPresentation assembleHistory(List<UUID> sourceIds, CombinedHistoryRowProjection projection) {
        try {
            Integer[] ordinals = projection.getCommonPresentationOrdinals();
            UUID[] rawSourceIds = projection.getCommonPresentationSourceIds();
            UUID[] referenceIds = projection.getCommonPresentationReferenceAnalysisIds();
            String[] platforms = projection.getCommonPresentationPlatforms();
            String[] videoIds = projection.getCommonPresentationPlatformVideoIds();
            String[] urls = projection.getCommonPresentationSourceUrls();
            if (ordinals == null || rawSourceIds == null || referenceIds == null || platforms == null
                    || videoIds == null || urls == null || rawSourceIds.length != ordinals.length
                    || referenceIds.length != ordinals.length || platforms.length != ordinals.length
                    || videoIds.length != ordinals.length || urls.length != ordinals.length) {
                throw new IllegalStateException("Common presentation arrays are invalid");
            }
            List<SourceRow> rows = new ArrayList<>();
            for (int index = 0; index < ordinals.length; index++) {
                rows.add(new SourceRow(ordinals[index], rawSourceIds[index], referenceIds[index],
                        platforms[index], videoIds[index], urls[index]));
            }
            validateRows(sourceIds, rows);
            return new HistoryPresentation(toThumbnailSlots(rows), toSelectedReferences(rows));
        } catch (RuntimeException ignored) {
            return new HistoryPresentation(List.of(), null);
        }
    }

    private void validateRows(List<UUID> sourceIds, List<SourceRow> rows) {
        if (sourceIds == null || sourceIds.size() < 2 || sourceIds.size() > 5 || rows.size() != sourceIds.size()) {
            throw new IllegalStateException("Common lineage cardinality is invalid");
        }
        Set<UUID> expected = new HashSet<>(sourceIds);
        Set<UUID> actual = new HashSet<>();
        Set<UUID> referenceIds = new HashSet<>();
        for (int index = 0; index < rows.size(); index++) {
            SourceRow row = rows.get(index);
            String sourceUrl = blankToNull(row.sourceUrl());
            if (row.ordinal() == null || row.ordinal() != index
                    || row.sourceId() == null || row.referenceAnalysisId() == null
                    || !sourceIds.get(index).equals(row.sourceId())
                    || !actual.add(row.sourceId()) || !referenceIds.add(row.referenceAnalysisId())
                    || !Set.of("YOUTUBE", "INSTAGRAM", "TIKTOK").contains(row.platform())
                    || (sourceUrl != null && !isAbsoluteUrl(sourceUrl))) {
                throw new IllegalStateException("Common lineage order is invalid");
            }
        }
        if (!actual.equals(expected)) throw new IllegalStateException("Common lineage source IDs are invalid");
    }

    private List<CommonSelectedReferenceEmbed> toSelectedReferences(List<SourceRow> rows) {
        return rows.stream().map(row -> new CommonSelectedReferenceEmbed(
                row.sourceId(), row.referenceAnalysisId(), row.platform(),
                blankToNull(row.platformVideoId()), blankToNull(row.sourceUrl()))).toList();
    }

    private List<CommonReferenceAnalysisResponse.CommonThumbnailSlot> toThumbnailSlots(
            List<SourceRow> rows
    ) {
        // Source slots remain ordered for provider embeds; display thumbnails are retired.
        return rows.stream().map(row -> new CommonReferenceAnalysisResponse.CommonThumbnailSlot(
                row.sourceId(), row.platform(), null)).toList();
    }

    private String blankToNull(String value) { return value == null || value.isBlank() ? null : value; }
    private boolean isAbsoluteUrl(String value) {
        try { return URI.create(value).isAbsolute(); } catch (IllegalArgumentException ignored) { return false; }
    }

    private record SourceRow(Integer ordinal, UUID sourceId, UUID referenceAnalysisId,
                             String platform, String platformVideoId, String sourceUrl) {
        static SourceRow from(CommonReferenceThumbnailRowProjection row) {
            return new SourceRow(row.getOrdinal(), row.getLeafSourceId(), row.getReferenceAnalysisId(),
                    row.getPlatform(), row.getPlatformVideoId(), row.getSourceUrl());
        }
    }

    public record CompletedPresentation(
            List<CommonReferenceAnalysisResponse.CommonThumbnailSlot> thumbnailMosaic,
            List<CommonSelectedReferenceEmbed> selectedReferences
    ) { }

    public record HistoryPresentation(
            List<CommonReferenceAnalysisResponse.CommonThumbnailSlot> thumbnailMosaic,
            List<CommonSelectedReferenceEmbed> selectedReferences
    ) { }
}
