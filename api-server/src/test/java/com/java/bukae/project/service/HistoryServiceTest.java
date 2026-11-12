package com.java.bukae.project.service;

import com.java.bukae.project.dto.ProjectHistoryPlatform;
import com.java.bukae.project.dto.ProjectHistorySort;
import com.java.bukae.project.dto.response.CombinedHistoryItemResponse;
import com.java.bukae.project.dto.response.CombinedHistoryPageResponse;
import com.java.bukae.project.dto.response.CommonReferenceAnalysisSelectedReferencesResponse.CommonSelectedReferenceEmbed;
import com.java.bukae.project.dto.response.ProjectHistoryItemResponse;
import com.java.bukae.project.entity.CommonReferenceAnalysis;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.repository.CombinedHistoryRowProjection;
import com.java.bukae.project.repository.ProjectRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.SliceImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.TransactionDefinition;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class HistoryServiceTest {

    @Mock
    private PlatformTransactionManager transactionManager;
    @Mock
    private ProjectRepository projectRepository;
    @Mock
    private ProjectRetentionFeatureGate projectRetentionFeatureGate;
    @Mock
    private ProjectHistoryItemMapper projectHistoryItemMapper;
    @Mock
    private Clock applicationClock;
    @Mock
    private CommonReferenceThumbnailAssembler commonReferenceThumbnailAssembler;

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(value = com.java.bukae.project.entity.ReferenceFailure.class,
            names = {"KOREAN_NARRATIVE_REQUIRED", "MODEL_OUTPUT_INVALID", "PROVIDER_TEMPORARY_ERROR", "PROVIDER_RATE_LIMITED"})
    void historyNewFailuresAreExplicitlyOptInForReferenceAndCommon(com.java.bukae.project.entity.ReferenceFailure failure) {
        UUID owner = UUID.randomUUID();
        var now = LocalDateTime.of(2026, 8, 1, 12, 0);
        given(applicationClock.instant()).willReturn(Instant.parse("2026-08-01T03:00:00Z"));
        var reference = mock(CombinedHistoryRowProjection.class);
        given(reference.getItemType()).willReturn("REFERENCE");
        given(reference.getReferenceStatus()).willReturn("FAILED");
        given(reference.getReferenceFailure()).willReturn(failure.name());
        var common = mock(CombinedHistoryRowProjection.class);
        given(common.getItemType()).willReturn("COMMON");
        given(common.getCommonStatus()).willReturn("FAILED");
        given(common.getCommonFailure()).willReturn(failure.name());
        given(projectRepository.findCombinedHistory(owner, null, "NEWEST", null, null, false, now, PageRequest.of(0, 20)))
                .willReturn(new SliceImpl<>(List.of(reference, common)));
        var service = new HistoryService(projectRepository, projectRetentionFeatureGate, projectHistoryItemMapper,
                applicationClock, commonReferenceThumbnailAssembler, transactionManager);
        var legacy = service.getHistory(owner, null, null, null, null, false, 0, 20);
        var opted = service.getHistory(owner, null, null, null, null, false, 0, 20, true);
        var expectedLegacy = failure == com.java.bukae.project.entity.ReferenceFailure.PROVIDER_RATE_LIMITED
                ? failure : com.java.bukae.project.entity.ReferenceFailure.INTERNAL;
        assertThat(legacy.items().get(0).reference().failure()).isEqualTo(expectedLegacy);
        assertThat(legacy.items().get(1).common().failure()).isEqualTo(expectedLegacy);
        assertThat(opted.items().get(0).reference().failure()).isEqualTo(failure);
        assertThat(opted.items().get(1).common().failure()).isEqualTo(failure);
    }

    @Test
    void getHistory_shouldMapProjectAndReferenceUnionWithGlobalPageMetadata() {
        UUID userId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID generationRequestId = UUID.randomUUID();
        UUID referenceAnalysisId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        UUID categoryA = UUID.randomUUID();
        UUID categoryB = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.of(2026, 8, 1, 12, 0);
        Project project = Project.builder()
                .projectId(projectId)
                .userId(userId)
                .build();
        ProjectHistoryItemResponse projectResponse = new ProjectHistoryItemResponse(
                projectId,
                "프로젝트 제목",
                "https://example.com/project",
                "https://storage.example/thumb.jpg",
                "대표 문구",
                12.5,
                generationRequestId,
                "COMPLETED",
                now.minusDays(2),
                now.minusDays(1),
                "YOUTUBE",
                now.minusDays(1),
                "BETA",
                now.plusDays(28),
                28,
                "ACTIVE"
        );
        CombinedHistoryRowProjection projectRow = mock(CombinedHistoryRowProjection.class);
        given(projectRow.getItemType()).willReturn("PROJECT");
        given(projectRow.getItemId()).willReturn(projectId);
        given(projectRow.getProjectId()).willReturn(projectId);
        given(projectRow.getOccurredAt()).willReturn(now.minusDays(2));

        CombinedHistoryRowProjection referenceRow = mock(CombinedHistoryRowProjection.class);
        given(referenceRow.getItemType()).willReturn("REFERENCE");
        given(referenceRow.getItemId()).willReturn(referenceAnalysisId);
        given(referenceRow.getReferenceAnalysisId()).willReturn(referenceAnalysisId);
        given(referenceRow.getSourceId()).willReturn(sourceId);
        given(referenceRow.getReferenceTitle()).willReturn("레퍼런스 제목");
        given(referenceRow.getReferencePlatform()).willReturn("YOUTUBE");
        given(referenceRow.getReferencePlatformVideoId()).willReturn("video-1");
        given(referenceRow.getReferenceStatus()).willReturn("QUEUED");
        given(referenceRow.getReferenceCreatedAt()).willReturn(now.minusDays(1));
        given(referenceRow.getReferenceUpdatedAt()).willReturn(now.minusHours(1));
        given(referenceRow.getOccurredAt()).willReturn(now.minusDays(1));
        given(referenceRow.getCategoryIds()).willReturn(new UUID[]{categoryB, categoryA, categoryB});

        PageRequest pageRequest = PageRequest.of(0, 2);
        given(projectRetentionFeatureGate.enforcementEnabled()).willReturn(false);
        given(applicationClock.instant()).willReturn(Instant.parse("2026-08-01T03:00:00Z"));
        given(projectRepository.findCombinedHistory(
                userId, "YOUTUBE", "OLDEST", null, null, false, now, pageRequest
        )).willReturn(new SliceImpl<>(List.of(projectRow, referenceRow), pageRequest, true));
        given(projectRepository.findAllById(List.of(projectId))).willReturn(List.of(project));
        given(transactionManager.getTransaction(org.mockito.ArgumentMatchers.any())).willAnswer(invocation -> {
            TransactionDefinition definition = invocation.getArgument(0);
            assertThat(definition.isReadOnly()).isTrue();
            return new SimpleTransactionStatus();
        });
        given(projectHistoryItemMapper.toResponse(project)).willReturn(projectResponse);

        CombinedHistoryPageResponse response = new HistoryService(
                projectRepository,
                projectRetentionFeatureGate,
                projectHistoryItemMapper,
                applicationClock, commonReferenceThumbnailAssembler, transactionManager
        ).getHistory(userId, ProjectHistoryPlatform.YOUTUBE, ProjectHistorySort.OLDEST, -1, 2);

        assertThat(response.page()).isZero();
        assertThat(response.size()).isEqualTo(2);
        assertThat(response.hasPrevious()).isFalse();
        assertThat(response.hasNext()).isTrue();
        assertThat(response.items()).hasSize(2);
        assertThat(response.items().get(0).itemType()).isEqualTo(CombinedHistoryItemResponse.ItemType.PROJECT);
        assertThat(response.items().get(0).project()).isSameAs(projectResponse);
        assertThat(response.items().get(0).project().generationRequestId()).isEqualTo(generationRequestId);
        assertThat(response.items().get(1).itemType()).isEqualTo(CombinedHistoryItemResponse.ItemType.REFERENCE);
        assertThat(response.items().get(1).status()).isEqualTo("QUEUED");
        assertThat(response.items().get(1).reference().categoryIds())
                .containsExactlyElementsOf(List.of(categoryA, categoryB).stream().sorted().toList());
        assertThat(response.items().get(1).reference().failure()).isNull();
        verify(projectRepository).findCombinedHistory(
                userId, "YOUTUBE", "OLDEST", null, null, false, now, pageRequest
        );
    }

    @Test
    void referenceOnlyPageShortCircuitsCommonBatchLookup() {
        UUID userId = UUID.randomUUID();
        UUID referenceId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.of(2026, 9, 1, 12, 0);
        CombinedHistoryRowProjection referenceRow = mock(CombinedHistoryRowProjection.class);
        given(referenceRow.getItemType()).willReturn("REFERENCE");
        given(referenceRow.getItemId()).willReturn(referenceId);
        given(referenceRow.getReferenceAnalysisId()).willReturn(referenceId);
        given(referenceRow.getSourceId()).willReturn(sourceId);
        given(referenceRow.getReferenceStatus()).willReturn("QUEUED");
        given(referenceRow.getReferenceCreatedAt()).willReturn(now);
        given(referenceRow.getReferenceUpdatedAt()).willReturn(now);
        given(referenceRow.getOccurredAt()).willReturn(now);
        given(projectRetentionFeatureGate.enforcementEnabled()).willReturn(false);
        given(applicationClock.instant()).willReturn(Instant.parse("2026-09-01T03:00:00Z"));
        PageRequest pageRequest = PageRequest.of(0, 20);
        given(projectRepository.findCombinedHistory(userId, null, "NEWEST", null, null, false, now, pageRequest))
                .willReturn(new SliceImpl<>(List.of(referenceRow), pageRequest, false));

        org.mockito.Mockito.lenient().when(referenceRow.getReferenceThumbnailStorageKey()).thenReturn("users/old/references/old/thumbnail.jpg");

        CombinedHistoryPageResponse response = new HistoryService(projectRepository, projectRetentionFeatureGate,
                projectHistoryItemMapper, applicationClock,
                commonReferenceThumbnailAssembler, transactionManager).getHistory(userId, null, null, 0, 20);

        assertThat(response.items()).singleElement().extracting(CombinedHistoryItemResponse::itemType)
                .isEqualTo(CombinedHistoryItemResponse.ItemType.REFERENCE);
        assertThat(response.items().getFirst().reference().thumbnailUrl()).isNull();
        org.mockito.Mockito.verifyNoInteractions(commonReferenceThumbnailAssembler, transactionManager);
        verify(projectRepository, org.mockito.Mockito.never()).findAllById(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void referenceSourceMetadataUsesSharedSummaryOnlyWhenRequestedAndOmitsLegacySnapshots() throws Exception {
        UUID owner = UUID.randomUUID(), id = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.of(2026, 10, 28, 12, 0);
        var row = mock(CombinedHistoryRowProjection.class);
        given(row.getItemType()).willReturn("REFERENCE");
        given(row.getItemId()).willReturn(id);
        given(row.getReferenceAnalysisId()).willReturn(id);
        given(row.getReferenceStatus()).willReturn("QUEUED");
        given(applicationClock.instant()).willReturn(Instant.parse("2026-10-28T03:00:00Z"));
        var page = PageRequest.of(0, 20);
        given(projectRepository.findCombinedHistory(owner, null, "NEWEST", null, null, false, now, page))
                .willReturn(new SliceImpl<>(List.of(row), page, false));
        String snapshot = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(Map.of(
                "schemaVersion", "reference-source-metadata.v1", "collectedAt", "2026-10-28T01:00:00Z",
                "viewCount", 0, "caption", "private-list-text", "comments", Map.of("selection", "LATEST", "items", List.of())));
        given(row.getReferenceSourceMetadata()).willReturn(snapshot);
        var service = new HistoryService(projectRepository, projectRetentionFeatureGate, projectHistoryItemMapper,
                applicationClock, commonReferenceThumbnailAssembler, transactionManager);
        var included = service.getHistory(owner, null, null, null, null, true, 0, 20);
        assertThat(included.items().getFirst().reference().sourceMetadata().viewCount()).isZero();
        var json = new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules().valueToTree(included);
        assertThat(json.at("/items/0/reference/sourceMetadata/viewCount").longValue()).isZero();
        assertThat(json.at("/items/0/reference/sourceMetadata").has("caption")).isFalse();
        assertThat(json.at("/items/0/reference/sourceMetadata").has("comments")).isFalse();
        var excluded = service.getHistory(owner, null, null, null, null, false, 0, 20);
        assertThat(excluded.items().getFirst().reference().sourceMetadata()).isNull();
        verify(row, org.mockito.Mockito.times(1)).getReferenceSourceMetadata();
        given(row.getReferenceSourceMetadata()).willReturn(null);
        var legacy = service.getHistory(owner, null, null, null, null, true, 0, 20);
        assertThat(legacy.items().getFirst().reference().sourceMetadata()).isNull();
        assertThat(new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules().valueToTree(legacy)
                .at("/items/0/reference").has("sourceMetadata")).isFalse();
    }

    @Test
    void pendingIdeationHistoryUsesPurePresentationWhileLegacyAndTerminalRowsStayEmpty() {
        UUID userId = UUID.randomUUID();
        UUID completedId = UUID.randomUUID();
        UUID queuedId = UUID.randomUUID();
        UUID analyzingId = UUID.randomUUID();
        UUID persistingId = UUID.randomUUID();
        UUID legacyQueuedId = UUID.randomUUID();
        UUID failedId = UUID.randomUUID();
        UUID expiredId = UUID.randomUUID();
        List<CombinedHistoryRowProjection> rows = List.of(
                commonRow(completedId, "COMPLETED", null),
                commonRow(queuedId, "QUEUED", CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1),
                commonRow(analyzingId, "ANALYZING", CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1),
                commonRow(persistingId, "PERSISTING", CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1),
                commonRow(legacyQueuedId, "QUEUED", null),
                commonRow(failedId, "FAILED", CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1),
                commonRow(expiredId, "EXPIRED", CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1));
        Map<UUID, List<UUID>> expectedSourceIds = new LinkedHashMap<>();
        rows.subList(0, 4).forEach(row -> expectedSourceIds.put(
                row.getCommonAnalysisId(), List.of(row.getCommonSourceIds())));
        for (CombinedHistoryRowProjection row : rows.subList(0, 4)) {
            List<UUID> sourceIds = expectedSourceIds.get(row.getCommonAnalysisId());
            given(commonReferenceThumbnailAssembler.assembleHistory(sourceIds, row)).willReturn(
                    new CommonReferenceThumbnailAssembler.HistoryPresentation(List.of(),
                            List.of(new CommonSelectedReferenceEmbed(sourceIds.get(0), UUID.randomUUID(),
                                    "YOUTUBE", "video", "https://example.com/video"))));
        }
        LocalDateTime now = LocalDateTime.of(2026, 9, 22, 12, 0);
        PageRequest pageRequest = PageRequest.of(0, 20);
        given(projectRetentionFeatureGate.enforcementEnabled()).willReturn(false);
        given(applicationClock.instant()).willReturn(Instant.parse("2026-09-22T03:00:00Z"));
        given(projectRepository.findCombinedHistory(userId, null, "NEWEST", null, null, false, now, pageRequest))
                .willReturn(new SliceImpl<>(rows, pageRequest, false));

        CombinedHistoryPageResponse response = new HistoryService(projectRepository, projectRetentionFeatureGate,
                projectHistoryItemMapper, applicationClock,
                commonReferenceThumbnailAssembler, transactionManager).getHistory(userId, null, null, 0, 20);

        rows.subList(0, 4).forEach(row -> verify(commonReferenceThumbnailAssembler)
                .assembleHistory(expectedSourceIds.get(row.getCommonAnalysisId()), row));
        org.mockito.Mockito.verifyNoMoreInteractions(commonReferenceThumbnailAssembler);
        org.mockito.Mockito.verifyNoInteractions(transactionManager);
        verify(projectRepository, org.mockito.Mockito.never()).findAllById(org.mockito.ArgumentMatchers.any());
        assertThat(response.items().subList(0, 4))
                .allSatisfy(item -> assertThat(item.common().selectedReferences()).hasSize(1));
        assertThat(response.items().subList(4, 7))
                .allSatisfy(item -> assertThat(item.common().selectedReferences()).isNull());
    }

    private CombinedHistoryRowProjection commonRow(UUID commonId, String status, String contractVersion) {
        CombinedHistoryRowProjection row = mock(CombinedHistoryRowProjection.class);
        given(row.getItemType()).willReturn("COMMON");
        given(row.getItemId()).willReturn(commonId);
        given(row.getCommonAnalysisId()).willReturn(commonId);
        given(row.getCommonSourceIds()).willReturn(new UUID[]{UUID.randomUUID(), UUID.randomUUID()});
        given(row.getCommonStatus()).willReturn(status);
        given(row.getCommonContractVersion()).willReturn(contractVersion);
        return row;
    }
}
