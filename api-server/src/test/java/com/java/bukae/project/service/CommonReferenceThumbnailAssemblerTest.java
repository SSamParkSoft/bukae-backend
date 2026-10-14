package com.java.bukae.project.service;

import com.java.bukae.project.dto.response.CommonReferenceAnalysisResponse;
import com.java.bukae.project.entity.CommonReferenceAnalysisStatus;
import com.java.bukae.project.repository.CommonReferenceThumbnailQueryRepository;
import com.java.bukae.project.repository.CommonReferenceThumbnailRowProjection;
import com.java.bukae.project.repository.CombinedHistoryRowProjection;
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
    @Mock private ProjectStorageAssetService projectStorageAssetService;

    @Test
    void completedCommonPreservesLineageOrderAndNullSlots() {
        CommonReferenceThumbnailAssembler assembler = new CommonReferenceThumbnailAssembler(
                queryRepository);
        UUID userId = UUID.randomUUID();
        UUID commonId = UUID.randomUUID();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        given(queryRepository.findOrderedRows(userId, commonId)).willReturn(List.of(
                row(0, first, "YOUTUBE", "REFERENCE", UUID.randomUUID()),
                row(1, second, "INSTAGRAM", "PROJECT_BENCHMARK", UUID.randomUUID())));
        CommonReferenceThumbnailAssembler.CompletedPresentation result = assembler.assembleCompleted(
                userId, commonId, List.of(first, second), CommonReferenceAnalysisStatus.COMPLETED);

        assertThat(result.thumbnailMosaic()).extracting(CommonReferenceAnalysisResponse.CommonThumbnailSlot::sourceId).containsExactly(first, second);
        assertThat(result.thumbnailMosaic()).extracting(CommonReferenceAnalysisResponse.CommonThumbnailSlot::thumbnailUrl).containsOnlyNulls();
        assertThat(result.selectedReferences()).extracting(embed -> embed.sourceId()).containsExactly(first, second);
        assertThat(result.selectedReferences()).extracting(embed -> embed.platform()).containsExactly("YOUTUBE", "INSTAGRAM");
        org.mockito.Mockito.verifyNoInteractions(projectStorageAssetService);
    }

    @Test
    void completedCommonStillRejectsReorderedOrMissingSourceLineage() {
        CommonReferenceThumbnailAssembler assembler = new CommonReferenceThumbnailAssembler(queryRepository);
        UUID userId = UUID.randomUUID(), commonId = UUID.randomUUID();
        UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        given(queryRepository.findOrderedRows(userId, commonId)).willReturn(List.of(
                row(0, second, "YOUTUBE", "REFERENCE", UUID.randomUUID()),
                row(1, first, "INSTAGRAM", "REFERENCE", UUID.randomUUID())));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> assembler.assembleCompleted(
                userId, commonId, List.of(first, second), CommonReferenceAnalysisStatus.COMPLETED))
                .isInstanceOf(IllegalStateException.class).hasMessage("Common lineage order is invalid");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> assembler.assembleCompleted(
                userId, commonId, List.of(first), CommonReferenceAnalysisStatus.COMPLETED))
                .isInstanceOf(IllegalStateException.class).hasMessage("Common lineage cardinality is invalid");
    }

    @Test
    void nonCompletedCommonDoesNotReadOrSignPartialLineage() {
        CommonReferenceThumbnailAssembler assembler = new CommonReferenceThumbnailAssembler(
                queryRepository);
        assertThat(assembler.assemble(UUID.randomUUID(), UUID.randomUUID(), List.of(UUID.randomUUID(), UUID.randomUUID()),
                CommonReferenceAnalysisStatus.ANALYZING)).isEmpty();
        org.mockito.Mockito.verifyNoInteractions(queryRepository);
    }

    @Test
    void historyProjectionPreservesOrderNullSlotsAndAbsoluteUriSemanticsWithoutQuerying() {
        CommonReferenceThumbnailAssembler assembler = new CommonReferenceThumbnailAssembler(queryRepository);
        UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        CombinedHistoryRowProjection projection = presentation(new Integer[]{0, 1}, new UUID[]{first, second},
                new UUID[]{UUID.randomUUID(), UUID.randomUUID()}, new String[]{"YOUTUBE", "INSTAGRAM"},
                new String[]{null, " "}, new String[]{"custom:video", " "});
        var result = assembler.assembleHistory(List.of(first, second), projection);
        assertThat(result.thumbnailMosaic()).extracting(CommonReferenceAnalysisResponse.CommonThumbnailSlot::sourceId)
                .containsExactly(first, second);
        assertThat(result.thumbnailMosaic()).extracting(CommonReferenceAnalysisResponse.CommonThumbnailSlot::thumbnailUrl)
                .containsOnlyNulls();
        assertThat(result.selectedReferences()).extracting(embed -> embed.sourceId()).containsExactly(first, second);
        assertThat(result.selectedReferences()).extracting(embed -> embed.sourceUrl()).containsExactly("custom:video", null);
        assertThat(result.selectedReferences()).extracting(embed -> embed.platformVideoId()).containsOnlyNulls();
        org.mockito.Mockito.verifyNoInteractions(queryRepository);
    }

    @Test
    void historyProjectionDegradesMalformedArraysAndLineageWithoutAffectingOtherCards() {
        CommonReferenceThumbnailAssembler assembler = new CommonReferenceThumbnailAssembler(queryRepository);
        UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        UUID reference = UUID.randomUUID(), secondReference = UUID.randomUUID();
        List<CombinedHistoryRowProjection> invalid = List.of(
                presentation(new Integer[]{0, 2}, new UUID[]{first, second}, new UUID[]{reference, secondReference},
                        new String[]{"YOUTUBE", "INSTAGRAM"}, new String[]{null, null}, new String[]{null, null}),
                presentation(new Integer[]{0, 1}, new UUID[]{first, first}, new UUID[]{reference, secondReference},
                        new String[]{"YOUTUBE", "INSTAGRAM"}, new String[]{null, null}, new String[]{null, null}),
                presentation(new Integer[]{0, 1}, new UUID[]{first, second}, new UUID[]{reference, reference},
                        new String[]{"YOUTUBE", "INSTAGRAM"}, new String[]{null, null}, new String[]{null, null}),
                presentation(new Integer[]{0, 1}, new UUID[]{first, second}, new UUID[]{reference, secondReference},
                        new String[]{"YOUTUBE", "VIMEO"}, new String[]{null, null}, new String[]{null, null}),
                presentation(new Integer[]{0, 1}, new UUID[]{first, second}, new UUID[]{reference, secondReference},
                        new String[]{"YOUTUBE", "INSTAGRAM"}, new String[]{null, null}, new String[]{null, "relative/path"}),
                presentation(new Integer[]{0, 1}, new UUID[]{first}, new UUID[]{reference, secondReference},
                        new String[]{"YOUTUBE", "INSTAGRAM"}, new String[]{null, null}, new String[]{null, null}),
                presentation(new Integer[]{0, 1}, new UUID[]{first, second}, new UUID[]{reference, null},
                        new String[]{"YOUTUBE", "INSTAGRAM"}, new String[]{null, null}, new String[]{null, null}),
                presentation(null, null, null, null, null, null));
        invalid.forEach(projection -> {
            var result = assembler.assembleHistory(List.of(first, second), projection);
            assertThat(result.thumbnailMosaic()).isEmpty();
            assertThat(result.selectedReferences()).isNull();
        });
        var valid = assembler.assembleHistory(List.of(first, second), presentation(new Integer[]{0, 1},
                new UUID[]{first, second}, new UUID[]{reference, secondReference}, new String[]{"YOUTUBE", "INSTAGRAM"},
                new String[]{null, null}, new String[]{null, null}));
        assertThat(valid.selectedReferences()).hasSize(2);
        assertThat(assembler.assembleHistory(List.of(first), presentation(new Integer[]{0}, new UUID[]{first},
                new UUID[]{reference}, new String[]{"YOUTUBE"}, new String[]{null}, new String[]{null}))
                .selectedReferences()).isNull();
        org.mockito.Mockito.verifyNoInteractions(queryRepository);
    }

    private CombinedHistoryRowProjection presentation(Integer[] ordinals, UUID[] sourceIds, UUID[] referenceIds,
                                                     String[] platforms, String[] videoIds, String[] urls) {
        CombinedHistoryRowProjection projection = org.mockito.Mockito.mock(CombinedHistoryRowProjection.class);
        given(projection.getCommonPresentationOrdinals()).willReturn(ordinals);
        given(projection.getCommonPresentationSourceIds()).willReturn(sourceIds);
        given(projection.getCommonPresentationReferenceAnalysisIds()).willReturn(referenceIds);
        given(projection.getCommonPresentationPlatforms()).willReturn(platforms);
        given(projection.getCommonPresentationPlatformVideoIds()).willReturn(videoIds);
        given(projection.getCommonPresentationSourceUrls()).willReturn(urls);
        return projection;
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
            public String getReferenceThumbnailStorageKey() { return "users/old/references/old/thumbnail.jpg"; }
            public String getProjectThumbnailStorageKey() { return "users/old/projects/old/benchmark/thumbnail.jpg"; }
        };
    }

}
