package com.java.bukae.project.service;

import com.java.bukae.project.dto.response.CommonReferenceAnalysisResponse;
import com.java.bukae.project.entity.CommonReferenceAnalysisStatus;
import com.java.bukae.project.repository.CommonReferenceThumbnailQueryRepository;
import com.java.bukae.project.repository.CommonReferenceThumbnailRowProjection;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class CommonReferenceThumbnailAssemblerTest {

    @Mock private CommonReferenceThumbnailQueryRepository queryRepository;
    @Mock private ReferenceThumbnailStorageService referenceThumbnailStorageService;
    @Mock private ProjectStorageAssetService projectStorageAssetService;

    @Test
    void completedCommonPreservesLineageOrderAndNullSlots() {
        CommonReferenceThumbnailAssembler assembler = new CommonReferenceThumbnailAssembler(
                queryRepository, referenceThumbnailStorageService, projectStorageAssetService);
        UUID userId = UUID.randomUUID();
        UUID commonId = UUID.randomUUID();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        given(queryRepository.findOrderedRows(userId, commonId)).willReturn(List.of(
                row(0, first, "YOUTUBE", "REFERENCE", UUID.randomUUID()),
                row(1, second, "INSTAGRAM", "REFERENCE", UUID.randomUUID())));
        given(referenceThumbnailStorageService.signForOwner(userId, null, null)).willReturn(null);

        List<CommonReferenceAnalysisResponse.CommonThumbnailSlot> result = assembler.assemble(
                userId, commonId, List.of(first, second), CommonReferenceAnalysisStatus.COMPLETED);

        assertThat(result).extracting(CommonReferenceAnalysisResponse.CommonThumbnailSlot::sourceId)
                .containsExactly(first, second);
        assertThat(result).extracting(CommonReferenceAnalysisResponse.CommonThumbnailSlot::platform)
                .containsExactly("YOUTUBE", "INSTAGRAM");
        assertThat(result).extracting(CommonReferenceAnalysisResponse.CommonThumbnailSlot::thumbnailUrl)
                .containsOnlyNulls();
    }

    @Test
    void nonCompletedCommonDoesNotReadOrSignPartialLineage() {
        CommonReferenceThumbnailAssembler assembler = new CommonReferenceThumbnailAssembler(
                queryRepository, referenceThumbnailStorageService, projectStorageAssetService);
        assertThat(assembler.assemble(UUID.randomUUID(), UUID.randomUUID(), List.of(UUID.randomUUID(), UUID.randomUUID()),
                CommonReferenceAnalysisStatus.ANALYZING)).isEmpty();
        org.mockito.Mockito.verifyNoInteractions(queryRepository, referenceThumbnailStorageService, projectStorageAssetService);
    }

    @Test
    void historyBatchReturnsValidMetadataAndSoftFallsBackOnlyInvalidLegacyCard() {
        CommonReferenceThumbnailAssembler assembler = new CommonReferenceThumbnailAssembler(
                queryRepository, referenceThumbnailStorageService, projectStorageAssetService);
        UUID userId = UUID.randomUUID();
        UUID validCommon = UUID.randomUUID();
        UUID invalidCommon = UUID.randomUUID();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID invalidFirst = UUID.randomUUID();
        UUID invalidSecond = UUID.randomUUID();
        given(queryRepository.findOrderedRowsForHistory(userId, List.of(validCommon, invalidCommon))).willReturn(List.of(
                historyRow(validCommon, 0, first, "YOUTUBE", UUID.randomUUID()),
                historyRow(validCommon, 1, second, "INSTAGRAM", UUID.randomUUID()),
                historyRow(invalidCommon, 0, invalidFirst, "VIMEO", UUID.randomUUID()),
                historyRow(invalidCommon, 1, invalidSecond, "YOUTUBE", UUID.randomUUID())));
        given(referenceThumbnailStorageService.signForOwner(userId, null, null)).willReturn(null);

        Map<UUID, List<UUID>> expected = new LinkedHashMap<>();
        expected.put(validCommon, List.of(first, second));
        expected.put(invalidCommon, List.of(invalidFirst, invalidSecond));
        Map<UUID, CommonReferenceThumbnailAssembler.HistoryPresentation> result = assembler.assembleHistory(userId, expected);

        assertThat(result.get(validCommon).selectedReferences()).extracting(embed -> embed.sourceId())
                .containsExactly(first, second);
        assertThat(result.get(invalidCommon).selectedReferences()).isNull();
        verify(queryRepository).findOrderedRowsForHistory(userId, List.of(validCommon, invalidCommon));
    }

    private CommonReferenceThumbnailRowProjection row(int ordinal, UUID sourceId, String platform,
                                                       String originType, UUID referenceId) {
        return new CommonReferenceThumbnailRowProjection() {
            public UUID getCommonAnalysisId() { return null; }
            public Integer getOrdinal() { return ordinal; }
            public UUID getLeafSourceId() { return sourceId; }
            public String getPlatform() { return platform; }
            public String getOriginType() { return originType; }
            public UUID getOriginProjectId() { return null; }
            public UUID getReferenceAnalysisId() { return referenceId; }
            public String getSourceUrl() { return "https://example.com/" + sourceId; }
            public String getPlatformVideoId() { return "video-" + sourceId; }
            public String getReferenceThumbnailStorageKey() { return null; }
            public String getProjectThumbnailStorageKey() { return null; }
        };
    }

    private CommonReferenceThumbnailRowProjection historyRow(UUID commonId, int ordinal, UUID sourceId, String platform,
                                                              UUID referenceId) {
        return new CommonReferenceThumbnailRowProjection() {
            public UUID getCommonAnalysisId() { return commonId; }
            public Integer getOrdinal() { return ordinal; }
            public UUID getLeafSourceId() { return sourceId; }
            public String getPlatform() { return platform; }
            public String getOriginType() { return "REFERENCE"; }
            public UUID getOriginProjectId() { return null; }
            public UUID getReferenceAnalysisId() { return referenceId; }
            public String getSourceUrl() { return "https://example.com/" + sourceId; }
            public String getPlatformVideoId() { return "video-" + sourceId; }
            public String getReferenceThumbnailStorageKey() { return null; }
            public String getProjectThumbnailStorageKey() { return null; }
        };
    }
}
