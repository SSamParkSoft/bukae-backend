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
import java.util.Set;
import java.util.UUID;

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
        if (sourceIds == null || sourceIds.size() < 2 || sourceIds.size() > 5 || rows.size() != sourceIds.size()) {
            throw new IllegalStateException("Common lineage cardinality is invalid");
        }
        Set<UUID> expected = new HashSet<>(sourceIds);
        Set<UUID> actual = new HashSet<>();
        Set<UUID> referenceIds = new HashSet<>();
        List<CommonReferenceAnalysisResponse.CommonThumbnailSlot> slots = new ArrayList<>();
        List<CommonSelectedReferenceEmbed> selectedReferences = new ArrayList<>();
        for (int index = 0; index < rows.size(); index++) {
            CommonReferenceThumbnailRowProjection row = rows.get(index);
            if (row.getOrdinal() == null || row.getOrdinal() != index
                    || row.getLeafSourceId() == null || row.getReferenceAnalysisId() == null
                    || !sourceIds.get(index).equals(row.getLeafSourceId())
                    || !actual.add(row.getLeafSourceId()) || !referenceIds.add(row.getReferenceAnalysisId())
                    || !Set.of("YOUTUBE", "INSTAGRAM", "TIKTOK").contains(row.getPlatform())) {
                throw new IllegalStateException("Common lineage order is invalid");
            }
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
            selectedReferences.add(new CommonSelectedReferenceEmbed(
                    row.getLeafSourceId(), row.getReferenceAnalysisId(), row.getPlatform(),
                    blankToNull(row.getPlatformVideoId()), blankToNull(row.getSourceUrl())));
        }
        if (!actual.equals(expected)) {
            throw new IllegalStateException("Common lineage source IDs are invalid");
        }
        return new CompletedPresentation(List.copyOf(slots), List.copyOf(selectedReferences));
    }

    private String blankToNull(String value) { return value == null || value.isBlank() ? null : value; }

    public record CompletedPresentation(
            List<CommonReferenceAnalysisResponse.CommonThumbnailSlot> thumbnailMosaic,
            List<CommonSelectedReferenceEmbed> selectedReferences
    ) { }
}
