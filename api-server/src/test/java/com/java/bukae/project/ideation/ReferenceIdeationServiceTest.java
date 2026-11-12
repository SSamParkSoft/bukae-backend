package com.java.bukae.project.ideation;

import com.java.bukae.project.persistence.PersistenceTimeBudget;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.ReferenceAnalysisV3Fixture;
import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.entity.CommonReferenceAnalysis;
import com.java.bukae.user.entity.plan.PlanResourceType;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import com.java.bukae.project.repository.CommonReferenceAnalysisDispatchRepository;
import com.java.bukae.project.repository.CommonReferenceAnalysisLineageRepository;
import com.java.bukae.project.repository.CommonReferenceAnalysisRepository;
import com.java.bukae.project.repository.ReferenceAnalysisRepository;
import com.java.bukae.project.service.CommonReferenceAnalysisDispatchService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.plan.PlanAccessService;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import org.mockito.ArgumentCaptor;
import static org.mockito.BDDMockito.given;

@ExtendWith(MockitoExtension.class)
class ReferenceIdeationServiceTest {
    @Mock private PersistenceTimeBudget persistenceTimeBudget;
    @Mock CommonReferenceAnalysisRepository commonRepository;
    @Mock CommonReferenceAnalysisLineageRepository lineageRepository;
    @Mock CommonReferenceAnalysisDispatchRepository dispatchRepository;
    @Mock ReferenceAnalysisRepository referenceRepository;
    @Mock CommonReferenceAnalysisDispatchService dispatchService;
    @Mock AccountLifecycleFence accountLifecycleFence;
    @Mock PlanAccessService planAccessService;
    private ReferenceIdeationService service;

    @BeforeEach void setUp() { service = new ReferenceIdeationService(commonRepository, lineageRepository, dispatchRepository, referenceRepository, dispatchService, new ReferenceIdeationContractValidator(), accountLifecycleFence, planAccessService, persistenceTimeBudget); }

    @Test
    void optInDetailAndHistoryPreserveFailedCodeWithoutRecoveringHistoricalInternal() {
        UUID owner = UUID.randomUUID(), id = UUID.randomUUID();
        var analysis = CommonReferenceAnalysis.createReferenceIdeation(owner, List.of(), "failure-v2");
        ReflectionTestUtils.setField(analysis, "commonAnalysisId", id);
        analysis.fail(com.java.bukae.project.entity.ReferenceFailure.PROVIDER_TEMPORARY_ERROR);
        given(commonRepository.findByCommonAnalysisIdAndUserId(id, owner)).willReturn(java.util.Optional.of(analysis));
        given(commonRepository.findByUserIdAndContractVersionOrderByCreatedAtDescCommonAnalysisIdDesc(
                eq(owner), eq(CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1), any(Pageable.class)))
                .willReturn(new PageImpl<>(List.of(analysis)));
        assertThat(service.getOwned(owner, id).failure().code()).isEqualTo("INTERNAL");
        assertThat(service.getOwned(owner, id, true).failure().code()).isEqualTo("PROVIDER_TEMPORARY_ERROR");
        assertThat(service.listOwned(owner, 20, 0).items().getFirst().failure().retryable()).isFalse();
        assertThat(service.listOwned(owner, 20, 0, true).items().getFirst().failure().retryable()).isTrue();
    }

    @Test
    void oldThumbnailKeysRemainHiddenWhileSourceLineageAndOwnershipStayIntact() {
        UUID user = UUID.randomUUID(), first = UUID.randomUUID(), second = UUID.randomUUID();
        UUID otherUser = UUID.randomUUID();
        UUID firstRef = UUID.randomUUID(), secondRef = UUID.randomUUID();
        var analysis = com.java.bukae.project.entity.CommonReferenceAnalysis.createReferenceIdeation(user, List.of(first, second), "key");
        ReflectionTestUtils.setField(analysis, "commonAnalysisId", UUID.randomUUID());
        analysis.complete(Map.of("schemaVersion", "reference_ideation.v1"));
        given(commonRepository.findByCommonAnalysisIdAndUserId(analysis.getCommonAnalysisId(), user)).willReturn(Optional.of(analysis));
        given(commonRepository.findByCommonAnalysisIdAndUserId(analysis.getCommonAnalysisId(), otherUser)).willReturn(Optional.empty());
        given(planAccessService.canUseProResource(user, PlanResourceType.IDEATION, analysis.getCommonAnalysisId())).willReturn(true);
        given(lineageRepository.findByIdCommonAnalysisIdOrderByIdOrdinalAsc(analysis.getCommonAnalysisId())).willReturn(List.of(
                com.java.bukae.project.entity.CommonReferenceAnalysisLineage.of(analysis.getCommonAnalysisId(), 0, first,
                        com.java.bukae.project.entity.HistoryItemType.REFERENCE, firstRef),
                com.java.bukae.project.entity.CommonReferenceAnalysisLineage.of(analysis.getCommonAnalysisId(), 1, second,
                        com.java.bukae.project.entity.HistoryItemType.REFERENCE, secondRef)));
        for (UUID refId : List.of(firstRef, secondRef)) {
            UUID source = refId.equals(firstRef) ? first : second;
            given(referenceRepository.findByReferenceAnalysisIdAndUserId(refId, user)).willReturn(Optional.of(
                    ReferenceAnalysis.builder().referenceAnalysisId(refId).userId(user).sourceId(source).platform("YOUTUBE")
                            .platformVideoId("video").sourceUrl("https://example.com/video").thumbnailStorageKey("users/old/thumbnail.jpg").build()));
        }
        var response = service.getOwned(user, analysis.getCommonAnalysisId());
        org.assertj.core.api.Assertions.assertThat(response.sources()).extracting(ReferenceIdeationResponse.Source::sourceId).containsExactly(first, second);
        org.assertj.core.api.Assertions.assertThat(response.sources()).extracting(ReferenceIdeationResponse.Source::referenceAnalysisId).containsExactly(firstRef, secondRef);
        org.assertj.core.api.Assertions.assertThat(response.sources()).extracting(ReferenceIdeationResponse.Source::sourceUrl).containsOnly("https://example.com/video");
        org.assertj.core.api.Assertions.assertThat(response.sources()).extracting(ReferenceIdeationResponse.Source::thumbnailUrl).containsOnlyNulls();
        assertThat(response.result()).isEqualTo(analysis.getResultPayload());
        assertThat(response.promptAvailable()).isTrue();
        assertThat(response.reportAvailable()).isTrue();
        assertThatThrownBy(() -> service.getOwned(otherUser, analysis.getCommonAnalysisId()))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.REFERENCE_IDEATION_NOT_FOUND));
        verify(commonRepository).findByCommonAnalysisIdAndUserId(analysis.getCommonAnalysisId(), user);
        verify(commonRepository).findByCommonAnalysisIdAndUserId(analysis.getCommonAnalysisId(), otherUser);
        verify(lineageRepository).findByIdCommonAnalysisIdOrderByIdOrdinalAsc(analysis.getCommonAnalysisId());
        for (UUID refId : List.of(firstRef, secondRef)) {
            verify(referenceRepository).findByReferenceAnalysisIdAndUserId(refId, user);
        }
        verify(planAccessService).canUseProResource(user, PlanResourceType.IDEATION, analysis.getCommonAnalysisId());
        verifyNoMoreInteractions(commonRepository, lineageRepository, referenceRepository, planAccessService);
        verifyNoInteractions(dispatchRepository, dispatchService, accountLifecycleFence, persistenceTimeBudget);
    }

    @Test
    void listOwned_usesOwnerOffsetAndLookaheadWithoutMappingExtraRowOrWriting() {
        UUID owner = UUID.randomUUID();
        CommonReferenceAnalysis allowed = CommonReferenceAnalysis.createReferenceIdeation(owner, List.of(), "allowed");
        CommonReferenceAnalysis gated = CommonReferenceAnalysis.createReferenceIdeation(owner, List.of(), "gated");
        CommonReferenceAnalysis lookahead = CommonReferenceAnalysis.createReferenceIdeation(owner, List.of(), "lookahead");
        ReflectionTestUtils.setField(allowed, "commonAnalysisId", UUID.randomUUID());
        ReflectionTestUtils.setField(gated, "commonAnalysisId", UUID.randomUUID());
        ReflectionTestUtils.setField(lookahead, "commonAnalysisId", UUID.randomUUID());
        allowed.complete(Map.of("schemaVersion", "reference_ideation.v1"));
        gated.complete(Map.of("schemaVersion", "reference_ideation.v1"));
        given(commonRepository.findByUserIdAndContractVersionOrderByCreatedAtDescCommonAnalysisIdDesc(
                eq(owner), eq(CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1), any(Pageable.class)))
                .willReturn(new PageImpl<>(List.of(allowed, gated, lookahead)))
                .willReturn(new PageImpl<>(List.of(gated)));
        given(planAccessService.canUseProResource(owner, PlanResourceType.IDEATION, allowed.getCommonAnalysisId()))
                .willReturn(true);
        given(planAccessService.canUseProResource(owner, PlanResourceType.IDEATION, gated.getCommonAnalysisId()))
                .willReturn(false);

        var page = service.listOwned(owner, 2, 3);
        var lastPage = service.listOwned(owner, 2, 5);

        assertThat(page.items()).extracting(ReferenceIdeationResponse::referenceIdeationId)
                .containsExactly(allowed.getCommonAnalysisId(), gated.getCommonAnalysisId());
        assertThat(page.items()).extracting(ReferenceIdeationResponse::promptAvailable).containsExactly(true, false);
        assertThat(page.items()).extracting(ReferenceIdeationResponse::reportAvailable).containsExactly(true, false);
        assertThat(page.limit()).isEqualTo(2);
        assertThat(page.offset()).isEqualTo(3);
        assertThat(page.hasMore()).isTrue();
        assertThat(lastPage.items()).extracting(ReferenceIdeationResponse::referenceIdeationId)
                .containsExactly(gated.getCommonAnalysisId());
        assertThat(lastPage.hasMore()).isFalse();
        ArgumentCaptor<Pageable> pages = ArgumentCaptor.forClass(Pageable.class);
        verify(commonRepository, org.mockito.Mockito.times(2))
                .findByUserIdAndContractVersionOrderByCreatedAtDescCommonAnalysisIdDesc(
                        eq(owner), eq(CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1), pages.capture());
        assertThat(pages.getAllValues()).extracting(Pageable::getOffset).containsExactly(3L, 5L);
        assertThat(pages.getAllValues()).extracting(Pageable::getPageSize).containsOnly(3);
        verify(lineageRepository).findByIdCommonAnalysisIdOrderByIdOrdinalAsc(allowed.getCommonAnalysisId());
        verify(lineageRepository, org.mockito.Mockito.times(2))
                .findByIdCommonAnalysisIdOrderByIdOrdinalAsc(gated.getCommonAnalysisId());
        verify(planAccessService).canUseProResource(owner, PlanResourceType.IDEATION, allowed.getCommonAnalysisId());
        verify(planAccessService, org.mockito.Mockito.times(2))
                .canUseProResource(owner, PlanResourceType.IDEATION, gated.getCommonAnalysisId());
        verifyNoMoreInteractions(commonRepository, lineageRepository, planAccessService);
        verifyNoInteractions(referenceRepository, dispatchRepository, dispatchService, accountLifecycleFence, persistenceTimeBudget);
    }

    @Test
    void freshAdmissionReusesValidatedSourcesAndReplayStillResolvesOwnedLineage() throws Exception {
        ReflectionTestUtils.setField(service, "temporalEnabled", true);
        ReflectionTestUtils.setField(service, "ideationEnabled", true);
        UUID user = UUID.randomUUID();
        List<ReferenceAnalysis> refs = java.util.stream.IntStream.range(0, 2).mapToObj(index ->
                ReferenceAnalysis.builder().referenceAnalysisId(UUID.randomUUID()).userId(user)
                        .sourceId(UUID.randomUUID()).platform("YOUTUBE").platformVideoId("video-" + index)
                        .sourceUrl("https://example.com/" + index).thumbnailStorageKey("old/thumbnail")
                        .contractVersion(ReferenceAnalysis.CONTRACT_VERSION_V3)
                        .status(ReferenceAnalysisStatus.COMPLETED).resultPayload(ReferenceAnalysisV3Fixture.result()).build()).toList();
        var request = new CreateReferenceIdeationRequest(refs.stream().map(ref ->
                new CreateReferenceIdeationRequest.SourceSelection(ref.getSourceId().toString(), ref.getReferenceAnalysisId().toString())).toList());
        for (var ref : refs) given(referenceRepository.findByReferenceAnalysisIdAndUserId(ref.getReferenceAnalysisId(), user))
                .willReturn(Optional.of(ref));
        given(commonRepository.save(any())).willAnswer(invocation -> invocation.getArgument(0));

        var fresh = service.admit(user, request, "key");

        org.assertj.core.api.Assertions.assertThat(fresh.sources()).containsExactlyElementsOf(refs.stream().map(ref ->
                new ReferenceIdeationResponse.Source(ref.getSourceId(), ref.getReferenceAnalysisId(), ref.getPlatform(),
                        ref.getPlatformVideoId(), ref.getSourceUrl(), null)).toList());
        org.assertj.core.api.Assertions.assertThat(fresh.promptAvailable()).isFalse();
        org.assertj.core.api.Assertions.assertThat(fresh.reportAvailable()).isFalse();
        org.mockito.Mockito.verify(lineageRepository, org.mockito.Mockito.never()).findByIdCommonAnalysisIdOrderByIdOrdinalAsc(any());
        for (var ref : refs) org.mockito.Mockito.verify(referenceRepository).findByReferenceAnalysisIdAndUserId(ref.getReferenceAnalysisId(), user);
        org.mockito.Mockito.verifyNoMoreInteractions(referenceRepository);

        var analysis = com.java.bukae.project.entity.CommonReferenceAnalysis.createReferenceIdeation(user,
                refs.stream().map(ReferenceAnalysis::getSourceId).toList(), "key");
        given(commonRepository.findByUserIdAndIdempotencyKey(any(), any())).willReturn(Optional.of(analysis));
        var dispatch = org.mockito.Mockito.mock(com.java.bukae.project.entity.CommonReferenceAnalysisDispatch.class);
        given(dispatch.getRequestHash()).willReturn(ReflectionTestUtils.invokeMethod(service, "hash", user, "key", request.sources()));
        given(dispatchRepository.findByCommonAnalysisId(analysis.getCommonAnalysisId())).willReturn(Optional.of(dispatch));
        given(lineageRepository.findByIdCommonAnalysisIdOrderByIdOrdinalAsc(analysis.getCommonAnalysisId())).willReturn(
                java.util.stream.IntStream.range(0, 2).mapToObj(index -> com.java.bukae.project.entity.CommonReferenceAnalysisLineage.of(
                        analysis.getCommonAnalysisId(), index, refs.get(index).getSourceId(), com.java.bukae.project.entity.HistoryItemType.REFERENCE,
                        refs.get(index).getReferenceAnalysisId())).toList());
        var replay = service.admit(user, request, "key");
        org.assertj.core.api.Assertions.assertThat(replay.sources()).isEqualTo(fresh.sources());
        org.mockito.Mockito.verify(lineageRepository).findByIdCommonAnalysisIdOrderByIdOrdinalAsc(analysis.getCommonAnalysisId());
        for (var ref : refs) org.mockito.Mockito.verify(referenceRepository, org.mockito.Mockito.times(2))
                .findByReferenceAnalysisIdAndUserId(ref.getReferenceAnalysisId(), user);
    }

    @Test
    void closedGateRejectsAdmissionBeforePersistence() {
        UUID user = UUID.randomUUID();
        CreateReferenceIdeationRequest request = new CreateReferenceIdeationRequest(List.of(
                new CreateReferenceIdeationRequest.SourceSelection(UUID.randomUUID().toString(), UUID.randomUUID().toString()),
                new CreateReferenceIdeationRequest.SourceSelection(UUID.randomUUID().toString(), UUID.randomUUID().toString())));
        assertThatThrownBy(() -> service.admit(user, request, "key"))
                .isInstanceOfSatisfying(BusinessException.class, e -> org.assertj.core.api.Assertions.assertThat(e.getErrorCode()).isEqualTo(ErrorCode.REFERENCE_IDEATION_UNAVAILABLE));
    }

    @Test
    void selectionMustMatchOwnedCompletedV3Reference() {
        ReflectionTestUtils.setField(service, "temporalEnabled", true);
        ReflectionTestUtils.setField(service, "ideationEnabled", true);
        UUID user = UUID.randomUUID(); UUID source = UUID.randomUUID(); UUID refId = UUID.randomUUID();
        given(commonRepository.findByUserIdAndIdempotencyKey(any(), any())).willReturn(Optional.empty());
        given(referenceRepository.findByReferenceAnalysisIdAndUserId(refId, user)).willReturn(Optional.empty());
        CreateReferenceIdeationRequest request = new CreateReferenceIdeationRequest(List.of(
                new CreateReferenceIdeationRequest.SourceSelection(source.toString(), refId.toString()),
                new CreateReferenceIdeationRequest.SourceSelection(UUID.randomUUID().toString(), UUID.randomUUID().toString())));
        assertThatThrownBy(() -> service.admit(user, request, "key"))
                .isInstanceOfSatisfying(BusinessException.class, e -> org.assertj.core.api.Assertions.assertThat(e.getErrorCode()).isEqualTo(ErrorCode.REFERENCE_IDEATION_NOT_FOUND));
    }

    @Test
    void idempotencyStorageEncodingKeepsTheFullPublicKeyWithinTheLegacyColumn() throws Exception {
        String raw = "k".repeat(128);
        String expected = "reference-ideation∷" + java.util.HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8)));

        String stored = ReflectionTestUtils.invokeMethod(service, "storedKey", raw);

        org.assertj.core.api.Assertions.assertThat(stored).isEqualTo(expected).hasSize(83);
    }
}
