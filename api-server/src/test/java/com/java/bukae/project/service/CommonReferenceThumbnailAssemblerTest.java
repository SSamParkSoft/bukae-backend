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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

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

    private CommonReferenceThumbnailRowProjection row(int ordinal, UUID sourceId, String platform,
                                                       String originType, UUID referenceId) {
        return new CommonReferenceThumbnailRowProjection() {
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
}
