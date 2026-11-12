package com.java.bukae.project.service;

import com.java.bukae.project.persistence.PersistenceTimeBudget;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.entity.plan.PlanResourceType;
import com.java.bukae.project.dto.request.CreateReferenceAnalysisRequest;
import com.java.bukae.project.dto.request.CreateReferenceCategoryRequest;
import com.java.bukae.project.dto.response.ReferenceCleanupReceiptResponse;
import com.java.bukae.project.dto.response.ReferenceAnalysisResponse;
import com.java.bukae.project.dto.response.ReferenceAnalysisHistoryItemResponse;
import com.java.bukae.project.ReferenceAnalysisV3Fixture;
import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.ReferenceAnalysisV2Fixture;
import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import com.java.bukae.project.dto.ProjectHistoryPlatform;
import com.java.bukae.project.entity.ReferenceCleanupStatus;
import com.java.bukae.project.entity.ReferenceCleanupTrigger;
import com.java.bukae.project.entity.ReferenceFailure;
import com.java.bukae.project.entity.ReferencePrompt;
import com.java.bukae.project.entity.ReferencePromptPhase;
import com.java.bukae.project.entity.ReferenceSourceType;
import com.java.bukae.project.entity.ReferenceCategory;
import com.java.bukae.project.repository.CommonReferenceAnalysisRepository;
import com.java.bukae.project.repository.ReferenceAnalysisRepository;
import com.java.bukae.project.repository.ReferenceCategoryRepository;
import com.java.bukae.project.repository.ReferenceCleanupReceiptRepository;
import com.java.bukae.project.repository.ReferencePromptRepository;
import com.java.bukae.project.workflow.reference.ReferenceIntelligenceTemporalContract;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.plan.PlanAccessService;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

@ExtendWith(MockitoExtension.class)
class ReferenceIntelligenceServiceTest {
    @Mock private PersistenceTimeBudget persistenceTimeBudget;

    @Mock private ReferenceAnalysisRepository referenceAnalysisRepository;
    @Mock private CommonReferenceAnalysisRepository commonReferenceAnalysisRepository;
    @Mock private ReferencePromptRepository referencePromptRepository;
    @Mock private ReferenceCategoryRepository referenceCategoryRepository;
    @Mock private ReferenceCleanupReceiptRepository referenceCleanupReceiptRepository;
    @Mock private AccountLifecycleFence accountLifecycleFence;
    @Mock private PlanAccessService planAccessService;
    @Mock private ReferenceAnalysisDispatchService referenceAnalysisDispatchService;

    @InjectMocks private ReferenceIntelligenceService service;

    @Test
    void optInDetailLoadsOwnedFailureAndCategoriesWhileDefaultKeepsLegacyContract() {
        UUID owner = UUID.randomUUID(), id = UUID.randomUUID();
        var category = ReferenceCategory.create(owner, "분류", "분류");
        ReflectionTestUtils.setField(category, "categoryId", UUID.randomUUID());
        var analysis = ReferenceAnalysis.create(owner, UUID.randomUUID(), "https://youtu.be/failed",
                "YOUTUBE", "failed", "제목", "메모", "detail-v2", Set.of(category));
        analysis.fail(ReferenceFailure.MODEL_OUTPUT_INVALID);
        given(referenceAnalysisRepository.findPublicByReferenceAnalysisIdAndUserId(id, owner, ReferenceAnalysis.CONTRACT_VERSION_V3))
                .willReturn(Optional.of(analysis));
        var legacy = service.getIndividual(owner, id);
        var opted = service.getIndividual(owner, id, true);
        assertThat(legacy.failure().code()).isEqualTo("INTERNAL");
        assertThat(legacy.categoryIds()).isNull();
        assertThat(opted.failure().code()).isEqualTo("MODEL_OUTPUT_INVALID");
        assertThat(opted.failure().retryable()).isTrue();
        assertThat(opted.categoryIds()).containsExactly(category.getCategoryId());
        assertThat(opted.title()).isEqualTo("제목");
        assertThat(opted.memo()).isEqualTo("메모");
    }

    @Test
    void individualReplayUsesOriginalNormalizedFingerprintAfterMetadataEdits() {
        UUID userId = UUID.randomUUID();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        for (UUID id : List.of(first, second)) {
            ReferenceCategory category = ReferenceCategory.create(userId, "category", "category");
            ReflectionTestUtils.setField(category, "categoryId", id);
            given(referenceCategoryRepository.findByCategoryIdAndUserId(id, userId)).willReturn(Optional.of(category));
        }
        given(referenceAnalysisRepository.save(any())).willAnswer(invocation -> {
            ReferenceAnalysis analysis = invocation.getArgument(0);
            ReflectionTestUtils.setField(analysis, "referenceAnalysisId", UUID.randomUUID());
            return analysis;
        });
        service.createIndividual(userId, new CreateReferenceAnalysisRequest(
                " https://youtu.be/video ", " title ", List.of(first, second), "  "), "replay");
        ArgumentCaptor<ReferenceAnalysis> captor = ArgumentCaptor.forClass(ReferenceAnalysis.class);
        verify(referenceAnalysisRepository).save(captor.capture());
        ReferenceAnalysis stored = captor.getValue();
        assertThat(stored.getAdmissionFingerprint()).startsWith("v1:").hasSize(67);
        String originalFingerprint = stored.getAdmissionFingerprint();
        stored.updateTitle("edited title");
        stored.updateMemo("edited memo");
        stored.replaceCategories(Set.of());
        given(referenceAnalysisRepository.findByUserIdAndIdempotencyKey(userId, "replay")).willReturn(Optional.of(stored));
        var replay = service.createIndividual(userId, new CreateReferenceAnalysisRequest(
                "https://youtu.be/video", "title", List.of(second, first), null), "replay");
        assertThat(replay.referenceAnalysisId()).isEqualTo(stored.getReferenceAnalysisId());
        assertThat(stored.getAdmissionFingerprint()).isEqualTo(originalFingerprint);
        verify(referenceAnalysisDispatchService).createPending(stored);
        verify(referenceAnalysisRepository).save(any());
    }

    @Test
    void individualReplayRejectsChangedPayloadBeforePlanAdmissionOrDispatch() {
        UUID userId = UUID.randomUUID();
        ReferenceAnalysis existing = ReferenceAnalysis.create(userId, UUID.randomUUID(),
                "https://youtu.be/video", "YOUTUBE", "video", null, null, "key", Set.of(),
                ReferenceAdmissionFingerprint.of("https://youtu.be/video", null, null, List.of()));
        given(referenceAnalysisRepository.findByUserIdAndIdempotencyKey(userId, "key")).willReturn(Optional.of(existing));
        for (CreateReferenceAnalysisRequest changed : List.of(
                new CreateReferenceAnalysisRequest("https://youtu.be/other", null, List.of(), null),
                new CreateReferenceAnalysisRequest("https://youtu.be/video", "changed", List.of(), null),
                new CreateReferenceAnalysisRequest("https://youtu.be/video", null, List.of(), "changed"))) {
            assertThatThrownBy(() -> service.createIndividual(userId, changed, "key"))
                    .isInstanceOf(BusinessException.class)
                    .extracting(error -> ((BusinessException) error).getErrorCode())
                    .isEqualTo(ErrorCode.REFERENCE_ANALYSIS_IDEMPOTENCY_KEY_REUSED);
        }
        verifyNoInteractions(planAccessService, referenceAnalysisDispatchService);
        verify(referenceAnalysisRepository, never()).save(any());
    }

    @Test
    void admissionFingerprintCanonicalizesCategorySetAndFramesTextWithoutAmbiguity() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        String original = ReferenceAdmissionFingerprint.of("https://youtu.be/video", " title ", null,
                List.of(first, second));
        assertThat(ReferenceAdmissionFingerprint.of("https://youtu.be/video", "title", "  ",
                List.of(second, first, first))).isEqualTo(original);
        assertThat(ReferenceAdmissionFingerprint.of("https://youtu.be/video", "title", null,
                List.of(first))).isNotEqualTo(original);
        assertThat(ReferenceAdmissionFingerprint.of("https://youtu.be/video", "a;b", "c", List.of()))
                .isNotEqualTo(ReferenceAdmissionFingerprint.of("https://youtu.be/video", "a", "b;c", List.of()));
    }

    @Test
    void individualAdmissionStillRejectsDuplicateCategoryInput() {
        UUID owner = UUID.randomUUID();
        UUID categoryId = UUID.randomUUID();
        given(referenceCategoryRepository.findByCategoryIdAndUserId(categoryId, owner))
                .willReturn(Optional.of(ReferenceCategory.create(owner, "test", "test")));
        assertThatThrownBy(() -> service.createIndividual(owner, new CreateReferenceAnalysisRequest(
                "https://youtu.be/video", null, List.of(categoryId, categoryId), null), "duplicate"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("중복");
        verifyNoInteractions(planAccessService, referenceAnalysisDispatchService);
        verify(referenceAnalysisRepository, never()).save(any());
    }

    @Test
    void individualLegacyNullFingerprintRetainsKeyOnlyReplay() {
        UUID userId = UUID.randomUUID();
        ReferenceAnalysis legacy = ReferenceAnalysis.create(userId, UUID.randomUUID(),
                "https://youtu.be/video", "YOUTUBE", "video", null, null, "legacy", Set.of());
        given(referenceAnalysisRepository.findByUserIdAndIdempotencyKey(userId, "legacy")).willReturn(Optional.of(legacy));
        service.createIndividual(userId, new CreateReferenceAnalysisRequest(
                "https://youtu.be/other", "changed", List.of(), "changed"), "legacy");
        assertThat(legacy.getAdmissionFingerprint()).isNull();
        verify(planAccessService).admit(userId, com.java.bukae.user.entity.plan.PlanOperationType.REFERENCE_ANALYSIS,
                null, PlanResourceType.REFERENCE_ANALYSIS, null, false);
        verifyNoInteractions(referenceAnalysisDispatchService);
        verify(referenceAnalysisRepository, never()).save(any());
    }

    @Test
    void updateCategory_trimsNameAndPersistsNormalizedName() {
        UUID userId = UUID.randomUUID();
        UUID categoryId = UUID.randomUUID();
        ReferenceCategory category = ReferenceCategory.create(userId, "Before", "before");
        ReflectionTestUtils.setField(category, "categoryId", categoryId);
        given(referenceCategoryRepository.findByCategoryIdAndUserId(categoryId, userId))
                .willReturn(Optional.of(category));
        given(referenceCategoryRepository.findByUserIdAndNormalizedName(userId, "after"))
                .willReturn(Optional.empty());
        given(referenceCategoryRepository.save(category)).willReturn(category);

        var response = service.updateCategory(
                userId, categoryId, new CreateReferenceCategoryRequest("  AfTeR  "));

        assertThat(response.name()).isEqualTo("AfTeR");
        assertThat(category.getNormalizedName()).isEqualTo("after");
        verify(referenceCategoryRepository).save(category);
    }

    @Test
    void updateCategory_rejectsAnotherCategoryWithSameNormalizedName() {
        UUID userId = UUID.randomUUID();
        UUID categoryId = UUID.randomUUID();
        ReferenceCategory category = ReferenceCategory.create(userId, "Before", "before");
        ReferenceCategory duplicate = ReferenceCategory.create(userId, "Existing", "existing");
        ReflectionTestUtils.setField(category, "categoryId", categoryId);
        ReflectionTestUtils.setField(duplicate, "categoryId", UUID.randomUUID());
        given(referenceCategoryRepository.findByCategoryIdAndUserId(categoryId, userId))
                .willReturn(Optional.of(category));
        given(referenceCategoryRepository.findByUserIdAndNormalizedName(userId, "existing"))
                .willReturn(Optional.of(duplicate));

        assertThatThrownBy(() -> service.updateCategory(
                userId, categoryId, new CreateReferenceCategoryRequest(" Existing ")))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("동일한 category 이름");

        verify(referenceCategoryRepository, never()).save(category);
    }

    @Test
    void categoryMutationsRejectCategoryNotOwnedByUser() {
        UUID userId = UUID.randomUUID();
        UUID categoryId = UUID.randomUUID();
        given(referenceCategoryRepository.findByCategoryIdAndUserId(categoryId, userId))
                .willReturn(Optional.empty());

        assertThatThrownBy(() -> service.updateCategory(
                userId, categoryId, new CreateReferenceCategoryRequest("Renamed")))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.deleteCategory(userId, categoryId))
                .isInstanceOf(BusinessException.class);

        verify(referenceCategoryRepository, never()).deleteReferenceAnalysisLinks(categoryId);
        verify(referenceCategoryRepository, never()).delete(any());
    }

    @Test
    void deleteCategory_removesAllLinksBeforeDeletingOnlyCategory() {
        UUID userId = UUID.randomUUID();
        UUID categoryId = UUID.randomUUID();
        ReferenceCategory category = ReferenceCategory.create(userId, "Delete", "delete");
        ReflectionTestUtils.setField(category, "categoryId", categoryId);
        given(referenceCategoryRepository.findByCategoryIdAndUserId(categoryId, userId))
                .willReturn(Optional.of(category));

        service.deleteCategory(userId, categoryId);

        var order = inOrder(referenceCategoryRepository);
        order.verify(referenceCategoryRepository).deleteReferenceAnalysisLinks(categoryId);
        order.verify(referenceCategoryRepository).deleteProjectLinks(categoryId);
        order.verify(referenceCategoryRepository).deleteCommonAnalysisLinks(categoryId);
        order.verify(referenceCategoryRepository).delete(category);
    }

    @Test
    void individualAnalysis_sourceUrlOnlyNormalizesOptionalFieldsAndPersistsNoCategories() {
        UUID userId = UUID.randomUUID();
        given(referenceAnalysisRepository.findByUserIdAndIdempotencyKey(userId, "source-only"))
                .willReturn(Optional.empty());
        given(referenceAnalysisRepository.save(any())).willAnswer(invocation -> invocation.getArgument(0));

        ReferenceAnalysisResponse response = service.createIndividual(
                userId,
                new CreateReferenceAnalysisRequest("https://youtu.be/video", null, null, null),
                "source-only");

        ArgumentCaptor<ReferenceAnalysis> captor = ArgumentCaptor.forClass(ReferenceAnalysis.class);
        verify(referenceAnalysisRepository).save(captor.capture());
        ReferenceAnalysis saved = captor.getValue();
        assertThat(saved.getTitle()).isNull();
        assertThat(saved.getMemo()).isNull();
        assertThat(saved.getCategories()).isEmpty();
        assertThat(response.title()).isNull();
        assertThat(response.memo()).isNull();
        assertThat(ReferenceAnalysisHistoryItemResponse.from(saved).title()).isNull();
        verify(referenceAnalysisDispatchService).createPending(saved);
    }

    @Test
    void individualAnalysis_emptyOptionalFieldsNormalizeToNullAndEmptyCollection() {
        UUID userId = UUID.randomUUID();
        given(referenceAnalysisRepository.findByUserIdAndIdempotencyKey(userId, "empty-optionals"))
                .willReturn(Optional.empty());
        given(referenceAnalysisRepository.save(any())).willAnswer(invocation -> invocation.getArgument(0));

        service.createIndividual(
                userId,
                new CreateReferenceAnalysisRequest("https://youtu.be/video", "   ", List.of(), "   "),
                "empty-optionals");

        ArgumentCaptor<ReferenceAnalysis> captor = ArgumentCaptor.forClass(ReferenceAnalysis.class);
        verify(referenceAnalysisRepository).save(captor.capture());
        assertThat(captor.getValue().getTitle()).isNull();
        assertThat(captor.getValue().getMemo()).isNull();
        assertThat(captor.getValue().getCategories()).isEmpty();
    }

    @Test
    void history_usesRepositoryAdmissionAndPreservesMarkedNonterminalRows() {
        UUID userId = UUID.randomUUID();
        ReferenceAnalysis completed = completedFor(userId, "completed-v3", ReferenceAnalysisV3Fixture.result());
        ReferenceAnalysis queued = ReferenceAnalysis.create(
                userId, UUID.randomUUID(), "https://youtu.be/queued-v3", "YOUTUBE", "queued-v3",
                "queued-v3", null, "queued-v3", Set.of());
        given(referenceAnalysisRepository.findHistoryCreatedAtDesc(
                userId,
                null,
                null,
                null,
                PageRequest.of(0, 20)))
                .willReturn(new PageImpl<>(List.of(completed, queued), PageRequest.of(0, 20), 2));

        var response = service.history(userId, 0, 20, null, "CREATED_AT_DESC", null, null);

        assertThat(response.totalElements()).isEqualTo(2);
        assertThat(response.items()).extracting(ReferenceAnalysisHistoryItemResponse::status)
                .containsExactly(ReferenceAnalysisStatus.COMPLETED, ReferenceAnalysisStatus.QUEUED);
        verify(referenceAnalysisRepository).findHistoryCreatedAtDesc(
                userId,
                null,
                null,
                null,
                PageRequest.of(0, 20));
    }

    @Test
    void getIndividual_usesVersionMarkerLookupAndDoesNotMapLegacyRows() {
        UUID userId = UUID.randomUUID();
        UUID referenceAnalysisId = UUID.randomUUID();
        given(referenceAnalysisRepository.findPublicByReferenceAnalysisIdAndUserId(
                referenceAnalysisId, userId, ReferenceAnalysis.CONTRACT_VERSION_V3))
                .willReturn(Optional.empty());

        assertThatThrownBy(() -> service.getIndividual(userId, referenceAnalysisId))
                .isInstanceOf(BusinessException.class);

        verify(referenceAnalysisRepository).findPublicByReferenceAnalysisIdAndUserId(
                referenceAnalysisId, userId, ReferenceAnalysis.CONTRACT_VERSION_V3);
        verify(referenceAnalysisRepository, never()).findByReferenceAnalysisIdAndUserId(referenceAnalysisId, userId);
    }

    @Test
    void getIndividual_scopesSameIdToOwnerAndReadsPublicResultWithoutSideEffects() throws Exception {
        UUID owner = UUID.randomUUID(), otherUser = UUID.randomUUID(), analysisId = UUID.randomUUID();
        ReferenceAnalysis analysis = completedFor(owner, "owned-read", ReferenceAnalysisV3Fixture.result());
        ReflectionTestUtils.setField(analysis, "referenceAnalysisId", analysisId);
        analysis.attachThumbnailStorageKey("users/private/thumbnail.jpg");
        given(referenceAnalysisRepository.findPublicByReferenceAnalysisIdAndUserId(
                analysisId, owner, ReferenceAnalysis.CONTRACT_VERSION_V3)).willReturn(Optional.of(analysis));
        given(referenceAnalysisRepository.findPublicByReferenceAnalysisIdAndUserId(
                analysisId, otherUser, ReferenceAnalysis.CONTRACT_VERSION_V3)).willReturn(Optional.empty());
        given(planAccessService.canUseProResource(owner, PlanResourceType.REFERENCE_ANALYSIS, analysisId))
                .willReturn(true);

        var response = service.getIndividual(owner, analysisId);

        assertThat(response.referenceAnalysisId()).isEqualTo(analysisId);
        assertThat(response.result()).isEqualTo(analysis.getResultPayload())
                .doesNotContainKeys("thumbnailStorageKey", "thumbnail_storage_key");
        assertThat(new ObjectMapper().writeValueAsString(response)).doesNotContain("thumbnailStorageKey", "users/private/");
        assertThat(response.promptAvailable()).isTrue();
        assertThat(response.reportAvailable()).isTrue();
        assertThatThrownBy(() -> service.getIndividual(otherUser, analysisId))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND));

        verify(referenceAnalysisRepository).findPublicByReferenceAnalysisIdAndUserId(
                analysisId, owner, ReferenceAnalysis.CONTRACT_VERSION_V3);
        verify(referenceAnalysisRepository).findPublicByReferenceAnalysisIdAndUserId(
                analysisId, otherUser, ReferenceAnalysis.CONTRACT_VERSION_V3);
        verify(planAccessService).canUseProResource(owner, PlanResourceType.REFERENCE_ANALYSIS, analysisId);
        verifyNoMoreInteractions(referenceAnalysisRepository, planAccessService);
        verifyNoInteractions(referenceAnalysisDispatchService, accountLifecycleFence, persistenceTimeBudget,
                commonReferenceAnalysisRepository, referencePromptRepository, referenceCategoryRepository,
                referenceCleanupReceiptRepository);
    }

    @Test
    void history_keepsOwnerFiltersPaginationAndArtifactAvailabilityWithoutWrites() {
        UUID owner = UUID.randomUUID(), categoryId = UUID.randomUUID();
        ReferenceAnalysis allowed = completedFor(owner, "allowed", ReferenceAnalysisV3Fixture.result());
        ReferenceAnalysis gated = completedFor(owner, "gated", ReferenceAnalysisV3Fixture.result());
        UUID allowedId = UUID.randomUUID(), gatedId = UUID.randomUUID();
        ReflectionTestUtils.setField(allowed, "referenceAnalysisId", allowedId);
        ReflectionTestUtils.setField(gated, "referenceAnalysisId", gatedId);
        PageRequest page = PageRequest.of(1, 2);
        given(referenceAnalysisRepository.findHistoryCreatedAtAsc(owner, "COMPLETED", categoryId, "YOUTUBE", page))
                .willReturn(new PageImpl<>(List.of(allowed, gated), page, 5));
        given(planAccessService.canUseProResource(owner, PlanResourceType.REFERENCE_ANALYSIS, allowedId)).willReturn(true);
        given(planAccessService.canUseProResource(owner, PlanResourceType.REFERENCE_ANALYSIS, gatedId)).willReturn(false);

        var response = service.history(owner, 1, 2, ReferenceAnalysisStatus.COMPLETED, "CREATED_AT_ASC", categoryId, ProjectHistoryPlatform.YOUTUBE);

        assertThat(response.items()).extracting(ReferenceAnalysisHistoryItemResponse::referenceAnalysisId)
                .containsExactly(allowedId, gatedId);
        assertThat(response.items()).extracting(ReferenceAnalysisHistoryItemResponse::promptAvailable)
                .containsExactly(true, false);
        assertThat(response.items()).extracting(ReferenceAnalysisHistoryItemResponse::reportAvailable)
                .containsExactly(true, false);
        assertThat(response.page()).isEqualTo(1);
        assertThat(response.size()).isEqualTo(2);
        assertThat(response.totalElements()).isEqualTo(5);
        assertThat(response.hasNext()).isTrue();
        assertThat(response.hasPrevious()).isTrue();
        verify(referenceAnalysisRepository).findHistoryCreatedAtAsc(owner, "COMPLETED", categoryId, "YOUTUBE", page);
        verify(planAccessService).canUseProResource(owner, PlanResourceType.REFERENCE_ANALYSIS, allowedId);
        verify(planAccessService).canUseProResource(owner, PlanResourceType.REFERENCE_ANALYSIS, gatedId);
        verifyNoMoreInteractions(referenceAnalysisRepository, planAccessService);
        verifyNoInteractions(referenceAnalysisDispatchService, accountLifecycleFence, persistenceTimeBudget);
    }

    @Test
    void betaReadsKeepAnalysisBodyButHideGatedPromptText() {
        UUID userId = UUID.randomUUID();
        UUID analysisId = UUID.randomUUID();
        ReferenceAnalysis analysis = completedFor(userId, "beta-result", ReferenceAnalysisV3Fixture.result());
        ReflectionTestUtils.setField(analysis, "referenceAnalysisId", analysisId);
        given(referenceAnalysisRepository.findPublicByReferenceAnalysisIdAndUserId(
                analysisId, userId, ReferenceAnalysis.CONTRACT_VERSION_V3)).willReturn(Optional.of(analysis));

        ReferenceAnalysisResponse result = service.getIndividual(userId, analysisId);

        assertThat(result.result()).isNotNull();
        assertThat(result.promptAvailable()).isFalse();
        assertThat(result.reportAvailable()).isFalse();

        UUID promptId = UUID.randomUUID();
        ReferencePrompt prompt = ReferencePrompt.create(
                userId, ReferenceSourceType.INDIVIDUAL, analysisId, ReferencePromptPhase.PHASE_1, 1, "prompt-key");
        ReflectionTestUtils.setField(prompt, "promptId", promptId);
        prompt.complete("gated prompt text");
        given(referencePromptRepository.findByPromptIdAndUserId(promptId, userId)).willReturn(Optional.of(prompt));

        assertThat(service.getPrompt(userId, promptId).promptText()).isNull();
    }

    @Test
    void individualAnalysis_populatedLegacyOptionalFieldsRemainTrimmedAndValidated() {
        UUID userId = UUID.randomUUID();
        UUID categoryId = UUID.randomUUID();
        ReferenceCategory category = ReferenceCategory.create(userId, "Demo", "demo");
        given(referenceAnalysisRepository.findByUserIdAndIdempotencyKey(userId, "legacy"))
                .willReturn(Optional.empty());
        given(referenceCategoryRepository.findByCategoryIdAndUserId(categoryId, userId))
                .willReturn(Optional.of(category));
        given(referenceAnalysisRepository.save(any())).willAnswer(invocation -> invocation.getArgument(0));

        service.createIndividual(
                userId,
                new CreateReferenceAnalysisRequest("https://youtu.be/video", "  legacy title  ",
                        List.of(categoryId), "  legacy memo  "),
                "legacy");

        ArgumentCaptor<ReferenceAnalysis> captor = ArgumentCaptor.forClass(ReferenceAnalysis.class);
        verify(referenceAnalysisRepository).save(captor.capture());
        assertThat(captor.getValue().getTitle()).isEqualTo("legacy title");
        assertThat(captor.getValue().getMemo()).isEqualTo("legacy memo");
        assertThat(captor.getValue().getCategories()).containsExactly(category);
    }

    @Test
    void metadataGateRejectsInvalidDurationAndRequiresExistingAdmission() {
        UUID userId = UUID.randomUUID();
        UUID analysisId = UUID.randomUUID();
        ReferenceAnalysis analysis = ReferenceAnalysis.create(
                userId, UUID.randomUUID(), "https://youtu.be/video", "YOUTUBE", "video",
                "title", null, "key", Set.of());
        given(referenceAnalysisRepository.findByReferenceAnalysisIdAndUserIdForUpdate(analysisId, userId))
                .willReturn(Optional.of(analysis));
        given(referenceAnalysisRepository.save(any())).willAnswer(invocation -> invocation.getArgument(0));

        assertThatThrownBy(() -> service.authorizeAfterMetadata(userId, analysisId, 181, List.of()))
                .isInstanceOf(ReferenceDurationContractException.class)
                .hasMessageContaining(ReferenceDurationContractException.PUBLIC_CODE);
        verify(planAccessService, never()).requireAdmitted(userId, analysisId);

        service.authorizeAfterMetadata(userId, analysisId, 120, List.of(
                Map.of("startTimeSec", 0, "endTimeSec", 10)));
        verify(planAccessService).requireAdmitted(userId, analysisId);
        assertThat(analysis.getStatus()).isEqualTo(ReferenceAnalysisStatus.ANALYZING);
    }

    @Test
    void sourceSnapshotPersistsOnceAndCannotRefreshThroughReplayOrTerminalCallbacks() {
        UUID owner = UUID.randomUUID(), id = UUID.randomUUID();
        var analysis = ReferenceAnalysis.create(owner, UUID.randomUUID(), "https://youtu.be/video", "YOUTUBE", "video",
                "User title", null, "snapshot-key", Set.of());
        given(referenceAnalysisRepository.findByReferenceAnalysisIdAndUserIdForUpdate(id, owner)).willReturn(Optional.of(analysis));
        given(referenceAnalysisRepository.save(any())).willAnswer(invocation -> invocation.getArgument(0));
        var snapshot = Map.of("schemaVersion", "reference-source-metadata.v1", "collectedAt", "2026-10-27T01:00:00Z",
                "viewCount", 0, "title", "Provider title", "raw", "private");
        var response = service.authorizeAfterMetadata(owner, id, new java.math.BigDecimal("120"), List.of(), null, snapshot);
        assertThat(response.sourceMetadata().viewCount()).isZero();
        assertThat(response.sourceMetadata().title()).isEqualTo("Provider title");
        assertThat(response.title()).isEqualTo("User title");
        assertThat(analysis.getSourceMetadata()).doesNotContainKey("raw");
        service.authorizeAfterMetadata(owner, id, new java.math.BigDecimal("120"), List.of(), null, Map.of());
        assertThat(analysis.getSourceMetadata()).containsEntry("viewCount", 0L);
        analysis.fail(ReferenceFailure.INTERNAL);
        service.authorizeAfterMetadata(owner, id, new java.math.BigDecimal("120"), List.of(), null, Map.of());
        assertThat(analysis.getSourceMetadata()).containsEntry("viewCount", 0L);
        assertThat(analysis.getStatus()).isEqualTo(ReferenceAnalysisStatus.FAILED);
    }

    @Test
    void malformedOptionalSnapshotDoesNotFailCoreAuthorization() {
        UUID owner = UUID.randomUUID(), id = UUID.randomUUID();
        var analysis = ReferenceAnalysis.create(owner, UUID.randomUUID(), "https://youtu.be/video", "YOUTUBE", "video",
                null, null, "bad-snapshot-key", Set.of());
        given(referenceAnalysisRepository.findByReferenceAnalysisIdAndUserIdForUpdate(id, owner)).willReturn(Optional.of(analysis));
        given(referenceAnalysisRepository.save(any())).willAnswer(invocation -> invocation.getArgument(0));
        var response = service.authorizeAfterMetadata(owner, id, new java.math.BigDecimal("120"), List.of(), null, "malformed");
        assertThat(response.status()).isEqualTo(ReferenceAnalysisStatus.ANALYZING);
        assertThat(response.sourceMetadata()).isNull();
    }

    @Test
    void metricSortUsesSharedDatabaseQueryBeforePagination() {
        UUID owner = UUID.randomUUID(), category = UUID.randomUUID();
        var page = org.springframework.data.domain.PageRequest.of(1, 20);
        for (var entry : Map.of("VIEW_COUNT_DESC", "viewCount", "LIKE_COUNT_DESC", "likeCount",
                "COMMENT_COUNT_DESC", "commentCount", "SHARE_COUNT_DESC", "shareCount", "SAVE_COUNT_DESC", "saveCount").entrySet()) {
            given(referenceAnalysisRepository.findHistoryMetricDesc(owner, "QUEUED", category, "YOUTUBE", entry.getValue(), page))
                    .willReturn(new org.springframework.data.domain.PageImpl<>(List.of(), page, 0));
            service.history(owner, 1, 99, ReferenceAnalysisStatus.QUEUED, entry.getKey(), category, ProjectHistoryPlatform.YOUTUBE);
            verify(referenceAnalysisRepository).findHistoryMetricDesc(owner, "QUEUED", category, "YOUTUBE", entry.getValue(), page);
        }
    }

    @Test
    void metadataTitleUsesFirstNonblankLineAndPreservesUserTitle() {
        UUID userId = UUID.randomUUID();
        UUID analysisId = UUID.randomUUID();
        ReferenceAnalysis analysis = ReferenceAnalysis.create(
                userId, UUID.randomUUID(), "https://youtu.be/video", "YOUTUBE", "video",
                null, null, "key", Set.of());
        given(referenceAnalysisRepository.findByReferenceAnalysisIdAndUserIdForUpdate(analysisId, userId))
                .willReturn(Optional.of(analysis));
        given(referenceAnalysisRepository.save(any())).willAnswer(invocation -> invocation.getArgument(0));
        service.authorizeAfterMetadata(userId, analysisId, new java.math.BigDecimal("120"), List.of(),
                "\n  \n  원본 제목 #tag  \nsecond line");
        assertThat(analysis.getTitle()).isEqualTo("원본 제목 #tag");
        analysis.updateTitle("User rename");
        service.authorizeAfterMetadata(userId, analysisId, new java.math.BigDecimal("120"), List.of(), "Provider title");
        assertThat(analysis.getTitle()).isEqualTo("User rename");
    }

    @Test
    void metadataTitlePreservesAbsentTextAndUtf16Boundary() {
        ReferenceAnalysis analysis = ReferenceAnalysis.create(
                UUID.randomUUID(), UUID.randomUUID(), "https://youtu.be/video", "YOUTUBE", "video",
                "  ", null, "key", Set.of());
        analysis.fillTitleFromSourceText(null);
        analysis.fillTitleFromSourceText("\n  \n");
        assertThat(analysis.getTitle()).isEqualTo("  ");
        analysis.fillTitleFromSourceText("a".repeat(199) + "😀" + "tail");
        assertThat(analysis.getTitle()).isEqualTo("a".repeat(199));
        ReferenceAnalysis exact = ReferenceAnalysis.create(
                UUID.randomUUID(), UUID.randomUUID(), "https://youtu.be/exact", "YOUTUBE", "exact",
                null, null, "exact", Set.of());
        exact.fillTitleFromSourceText("a".repeat(198) + "😀tail");
        assertThat(exact.getTitle()).isEqualTo("a".repeat(198) + "😀").hasSize(200);
    }

    @Test
    void resultPersistenceCompletesPlanOperationWithDurableResult() {
        UUID userId = UUID.randomUUID();
        UUID analysisId = UUID.randomUUID();
        ReferenceAnalysis analysis = ReferenceAnalysis.create(
                userId, UUID.randomUUID(), "https://youtu.be/video", "YOUTUBE", "video",
                "title", null, "key", Set.of());
        analysis.authorizeMetadata(120, List.of());
        given(referenceAnalysisRepository.findByReferenceAnalysisIdAndUserIdForUpdate(analysisId, userId))
                .willReturn(Optional.of(analysis));
        given(referenceAnalysisRepository.save(any())).willAnswer(invocation -> invocation.getArgument(0));

        ReferenceAnalysisResponse response = service.persistIndividualResult(
                userId, analysisId,
                com.java.bukae.project.ReferenceAnalysisV3Fixture.result(new java.math.BigDecimal("120")), List.of(), UUID.randomUUID());

        verify(planAccessService).complete(userId, analysisId);
        assertThat(response.status()).isEqualTo(ReferenceAnalysisStatus.COMPLETED);
        assertThat(analysis.getPersistenceAckId()).isNotNull();
    }

    @Test
    void failureMarksPlanOperationOnceAndLateReplayCannotChangeTerminalState() {
        UUID userId = UUID.randomUUID();
        UUID analysisId = UUID.randomUUID();
        ReferenceAnalysis analysis = ReferenceAnalysis.create(
                userId, UUID.randomUUID(), "https://youtu.be/video", "YOUTUBE", "video",
                "title", null, "key", Set.of());
        analysis.authorizeMetadata(120, List.of());
        given(referenceAnalysisRepository.findByReferenceAnalysisIdAndUserIdForUpdate(analysisId, userId))
                .willReturn(Optional.of(analysis));
        given(referenceAnalysisRepository.save(any())).willAnswer(invocation -> invocation.getArgument(0));

        service.recordFailure(userId, analysisId, ReferenceFailure.INTERNAL);
        service.recordFailure(userId, analysisId, ReferenceFailure.INTERNAL);

        verify(planAccessService).fail(userId, analysisId);
        assertThat(analysis.getStatus()).isEqualTo(ReferenceAnalysisStatus.FAILED);
    }

    @Test
    void cleanupLifecycle_keepsBackendDurableAndPreservesSourceIdAcrossBothBranches() {
        UUID userId = UUID.randomUUID();
        UUID analysisId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        UUID ackId = UUID.randomUUID();
        ReferenceAnalysis completed = completed(sourceId);
        given(referenceAnalysisRepository.findByReferenceAnalysisIdAndUserId(analysisId, userId))
                .willReturn(Optional.of(completed));
        given(referenceAnalysisRepository.save(any())).willAnswer(invocation -> invocation.getArgument(0));

        var successDispatch = service.prepareReferenceCleanup(userId, analysisId, "wf-1", "/tmp/ai/wf-1",
                ackId, null, ReferenceCleanupTrigger.persistence_ack, 1);
        assertThat(successDispatch.sourceId()).isEqualTo(sourceId);
        assertThat(successDispatch.trigger()).isEqualTo("persistence_ack");
        assertThat(successDispatch.persistenceAckId()).isEqualTo(ackId);

        ReferenceAnalysis failed = ReferenceAnalysis.create(
                userId, sourceId, "https://youtu.be/video", "YOUTUBE", "video",
                "title", null, "key-failed", Set.of());
        failed.fail(ReferenceFailure.ANALYSIS_FAILED);
        given(referenceAnalysisRepository.findByReferenceAnalysisIdAndUserId(analysisId, userId))
                .willReturn(Optional.of(failed));
        LocalDateTime failedAt = LocalDateTime.of(2026, 7, 30, 12, 0);
        var failureDispatch = service.prepareReferenceCleanup(userId, analysisId, "wf-2", "/tmp/ai/wf-2",
                null, failedAt, ReferenceCleanupTrigger.failure_expiry, 1);
        assertThat(failureDispatch.sourceId()).isEqualTo(sourceId);
        assertThat(failureDispatch.persistenceAckId()).isNull();
        assertThat(failureDispatch.expiresAt()).isEqualTo(failedAt.plusHours(24));

        failed.recordCleanup(ReferenceCleanupStatus.FAILED_RETRYABLE, "retry-key",
                failedAt.plusHours(1), null, 1, "AI unavailable");
        var retryDispatch = service.prepareReferenceCleanup(userId, analysisId, "wf-2", "/tmp/ai/wf-2",
                null, failedAt, ReferenceCleanupTrigger.durable_expiry, 2);
        assertThat(retryDispatch.trigger()).isEqualTo("durable_expiry");
        assertThat(retryDispatch.sourceId()).isEqualTo(sourceId);
    }

    @Test
    void cleanupReceipt_isIdempotentAndStoresCanonicalVersion() {
        UUID sourceId = UUID.randomUUID();
        ReferenceAnalysis analysis = completed(sourceId);
        given(referenceCleanupReceiptRepository.findBySourceIdAndWorkFileIdAndReceiptVersion(
                sourceId, "wf-1", ReferenceIntelligenceTemporalContract.CLEANUP_RECEIPT_VERSION))
                .willReturn(Optional.empty());
        given(referenceAnalysisRepository.findBySourceId(sourceId)).willReturn(Optional.of(analysis));
        given(referenceCleanupReceiptRepository.save(any())).willAnswer(invocation -> invocation.getArgument(0));
        given(referenceAnalysisRepository.save(any())).willAnswer(invocation -> invocation.getArgument(0));
        LocalDateTime now = LocalDateTime.now();
        ReferenceCleanupReceiptResponse receipt = new ReferenceCleanupReceiptResponse(
                ReferenceIntelligenceTemporalContract.CLEANUP_RECEIPT_VERSION, sourceId, "wf-1",
                ReferenceCleanupStatus.DELETED, "receipt-key", now.plusHours(24), now, 1, now, null);

        assertThat(service.recordCleanupReceipt(receipt)).isEqualTo(receipt);
        assertThat(analysis.getCleanupStatus()).isEqualTo(ReferenceCleanupStatus.DELETED);
        verify(referenceCleanupReceiptRepository).save(any());
    }

    private ReferenceAnalysis completed(UUID sourceId) {
        ReferenceAnalysis analysis = ReferenceAnalysis.create(
                UUID.randomUUID(), sourceId, "https://youtu.be/video", "YOUTUBE", "video",
                "title", null, "key-" + sourceId, Set.<ReferenceCategory>of());
        analysis.authorizeMetadata(120, List.of());
        analysis.markPersisting();
        analysis.complete(Map.of(
                "schemaVersion", "reference-individual.v1",
                "summary3Lines", List.of("one", "two", "three")));
        return analysis;
    }

    private ReferenceAnalysis completedFor(UUID userId, String key, Map<String, Object> payload) {
        ReferenceAnalysis analysis = ReferenceAnalysis.create(
                userId, UUID.randomUUID(), "https://youtu.be/" + key, "YOUTUBE", key,
                key, null, key, Set.of());
        analysis.authorizeMetadata(1.5d, List.of());
        analysis.markPersisting();
        analysis.complete(payload);
        return analysis;
    }
}
