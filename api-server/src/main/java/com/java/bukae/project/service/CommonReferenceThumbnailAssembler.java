package com.java.bukae.project.service;

import com.java.bukae.project.dto.response.CommonReferenceAnalysisResponse;
import com.java.bukae.project.dto.response.CommonReferenceAnalysisSelectedReferencesResponse.CommonSelectedReferenceEmbed;
import com.java.bukae.project.repository.CommonReferenceThumbnailQueryRepository;
import com.java.bukae.project.repository.CommonReferenceThumbnailRowProjection;
import com.java.bukae.project.entity.CommonReferenceAnalysisStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.net.URI;

@Service
@RequiredArgsConstructor
public class CommonReferenceThumbnailAssembler {

    private final CommonReferenceThumbnailQueryRepository queryRepository;
    private final ReferenceThumbnailStorageService referenceThumbnailStorageService;
    private final ProjectStorageAssetService projectStorageAssetService;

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
        List<CommonReferenceThumbnailRowProjection> rows = queryRepository.findOrderedRows(userId, commonAnalysisId);
        validateRows(sourceIds, rows);
        return new CompletedPresentation(toThumbnailSlots(userId, rows), toSelectedReferences(rows));
    }

    /**
     * List-history availability boundary: legacy corruption degrades the individual card instead of the page.
     */
    public Map<UUID, HistoryPresentation> assembleHistory(
            UUID userId, Map<UUID, List<UUID>> completedSourceIdsByCommonId
    ) {
        if (completedSourceIdsByCommonId.isEmpty()) return Map.of();
        List<CommonReferenceThumbnailRowProjection> rows = queryRepository.findOrderedRowsForHistory(
                userId, List.copyOf(completedSourceIdsByCommonId.keySet()));
        Map<UUID, List<CommonReferenceThumbnailRowProjection>> rowsByCommonId = new LinkedHashMap<>();
        for (CommonReferenceThumbnailRowProjection row : rows) {
            if (row.getCommonAnalysisId() != null) {
                rowsByCommonId.computeIfAbsent(row.getCommonAnalysisId(), ignored -> new ArrayList<>()).add(row);
            }
        }
        Map<UUID, HistoryPresentation> presentations = new LinkedHashMap<>();
        for (Map.Entry<UUID, List<UUID>> entry : completedSourceIdsByCommonId.entrySet()) {
            try {
                List<CommonReferenceThumbnailRowProjection> commonRows = rowsByCommonId.getOrDefault(entry.getKey(), List.of());
                validateRows(entry.getValue(), commonRows);
                presentations.put(entry.getKey(), new HistoryPresentation(
                        toThumbnailSlots(userId, commonRows), toSelectedReferences(commonRows)));
            } catch (RuntimeException ignored) {
                presentations.put(entry.getKey(), new HistoryPresentation(List.of(), null));
            }
        }
        return Map.copyOf(presentations);
    }

    private void validateRows(List<UUID> sourceIds, List<CommonReferenceThumbnailRowProjection> rows) {
        if (sourceIds == null || sourceIds.size() < 2 || sourceIds.size() > 5 || rows.size() != sourceIds.size()) {
            throw new IllegalStateException("Common lineage cardinality is invalid");
        }
        Set<UUID> expected = new HashSet<>(sourceIds);
        Set<UUID> actual = new HashSet<>();
        Set<UUID> referenceIds = new HashSet<>();
        for (int index = 0; index < rows.size(); index++) {
            CommonReferenceThumbnailRowProjection row = rows.get(index);
            String sourceUrl = blankToNull(row.getSourceUrl());
            if (row.getOrdinal() == null || row.getOrdinal() != index
                    || row.getLeafSourceId() == null || row.getReferenceAnalysisId() == null
                    || !sourceIds.get(index).equals(row.getLeafSourceId())
                    || !actual.add(row.getLeafSourceId()) || !referenceIds.add(row.getReferenceAnalysisId())
                    || !Set.of("YOUTUBE", "INSTAGRAM", "TIKTOK").contains(row.getPlatform())
                    || (sourceUrl != null && !isAbsoluteUrl(sourceUrl))) {
                throw new IllegalStateException("Common lineage order is invalid");
            }
        }
        if (!actual.equals(expected)) throw new IllegalStateException("Common lineage source IDs are invalid");
    }

    private List<CommonSelectedReferenceEmbed> toSelectedReferences(List<CommonReferenceThumbnailRowProjection> rows) {
        return rows.stream().map(row -> new CommonSelectedReferenceEmbed(
                row.getLeafSourceId(), row.getReferenceAnalysisId(), row.getPlatform(),
                blankToNull(row.getPlatformVideoId()), blankToNull(row.getSourceUrl()))).toList();
    }

    private List<CommonReferenceAnalysisResponse.CommonThumbnailSlot> toThumbnailSlots(
            UUID userId, List<CommonReferenceThumbnailRowProjection> rows
    ) {
        List<CommonReferenceAnalysisResponse.CommonThumbnailSlot> slots = new ArrayList<>();
        for (CommonReferenceThumbnailRowProjection row : rows) {
            String signedUrl = null;
            try {
                if ("REFERENCE".equals(row.getOriginType())) {
                    signedUrl = referenceThumbnailStorageService.signForOwner(
                            userId, row.getReferenceAnalysisId(), row.getReferenceThumbnailStorageKey());
                } else if ("PROJECT_BENCHMARK".equals(row.getOriginType())) {
                    signedUrl = projectStorageAssetService.createSignedProjectAssetUrl(
                            userId, row.getOriginProjectId(), row.getProjectThumbnailStorageKey());
                }
            } catch (RuntimeException ignored) {
                signedUrl = null;
            }
            slots.add(new CommonReferenceAnalysisResponse.CommonThumbnailSlot(
                    row.getLeafSourceId(), row.getPlatform(), signedUrl));
        }
        return List.copyOf(slots);
    }

    private String blankToNull(String value) { return value == null || value.isBlank() ? null : value; }
    private boolean isAbsoluteUrl(String value) {
        try { return URI.create(value).isAbsolute(); } catch (IllegalArgumentException ignored) { return false; }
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
