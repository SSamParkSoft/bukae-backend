package com.java.bukae.project.ideation;

import com.java.bukae.project.entity.CommonReferenceAnalysis;
import com.java.bukae.project.entity.CommonReferenceAnalysisDispatch;
import com.java.bukae.project.entity.CommonReferenceAnalysisStatus;
import com.java.bukae.project.repository.CommonReferenceAnalysisDispatchRepository;
import com.java.bukae.project.repository.CommonReferenceAnalysisLineageRepository;
import com.java.bukae.project.repository.CommonReferenceAnalysisRepository;
import com.java.bukae.project.repository.ReferenceAnalysisRepository;
import com.java.bukae.project.service.CommonReferenceAnalysisDispatchService;
import com.java.bukae.project.service.ReferenceThumbnailStorageService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import com.java.bukae.user.repository.credit.CreditEventRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.credit.CreditCostPolicy;
import com.java.bukae.user.service.credit.CreditService;
import com.java.bukae.user.entity.credit.CreditEvent;
import com.java.bukae.user.entity.credit.CreditEventStatus;
import com.java.bukae.user.entity.credit.CreditEventType;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class ReferenceIdeationPersistenceFenceTest {
    @Mock CommonReferenceAnalysisRepository commonRepository;
    @Mock CommonReferenceAnalysisLineageRepository lineageRepository;
    @Mock CommonReferenceAnalysisDispatchRepository dispatchRepository;
    @Mock ReferenceAnalysisRepository referenceRepository;
    @Mock CommonReferenceAnalysisDispatchService dispatchService;
    @Mock ReferenceThumbnailStorageService thumbnailStorageService;
    @Mock AccountLifecycleFence accountLifecycleFence;
    @Mock CreditService creditService;
    @Mock CreditCostPolicy creditCostPolicy;
    @Mock CreditEventRepository creditEventRepository;

    @Test
    void persistenceRequiresTheDispatchedWorkflowRunAndRequestHash() {
        UUID user = UUID.randomUUID();
        UUID id = UUID.randomUUID();
        List<UUID> sources = List.of(UUID.randomUUID(), UUID.randomUUID());
        CommonReferenceAnalysis analysis = CommonReferenceAnalysis.builder().commonAnalysisId(id).userId(user)
                .sourceIds(sources).idempotencyKey("reference-ideation:key")
                .contractVersion(CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1).build();
        analysis.markAnalyzing();
        CommonReferenceAnalysisDispatch dispatch = CommonReferenceAnalysisDispatch.pending(
                id, user, "reference-ideation:key", "hash", "common-reference-analysis:" + id, Map.of());
        dispatch.markDispatching(java.time.LocalDateTime.now());
        dispatch.markDispatched("run-1", java.time.LocalDateTime.now());
        given(commonRepository.findByCommonAnalysisIdAndUserIdForUpdate(id, user)).willReturn(Optional.of(analysis));
        given(dispatchRepository.findByCommonAnalysisIdForUpdate(id)).willReturn(Optional.of(dispatch));

        ReferenceIdeationService service = new ReferenceIdeationService(commonRepository, lineageRepository,
                dispatchRepository, referenceRepository, dispatchService, thumbnailStorageService,
                new ReferenceIdeationContractValidator(), accountLifecycleFence, creditService, creditCostPolicy,
                creditEventRepository);

        assertThatThrownBy(() -> service.persistIdeationResult(user, id, result(sources), dispatch.getWorkflowId(), "late-run", "hash"))
                .isInstanceOf(com.java.bukae.exception.BusinessException.class);
        assertThat(service.persistIdeationResult(user, id, result(sources), dispatch.getWorkflowId(), "run-1", "hash").status())
                .isEqualTo(CommonReferenceAnalysisStatus.COMPLETED);
        assertThatThrownBy(() -> service.persistIdeationResult(user, id, result(sources), dispatch.getWorkflowId(), "late-run", "hash"))
                .isInstanceOf(com.java.bukae.exception.BusinessException.class);
        verify(commonRepository, org.mockito.Mockito.times(3)).findByCommonAnalysisIdAndUserIdForUpdate(id, user);
        verify(dispatchRepository, org.mockito.Mockito.times(3)).findByCommonAnalysisIdForUpdate(id);
    }

    @Test
    void failureCallbackIsFencedBeforeChangingAnIdeationStatus() {
        UUID user = UUID.randomUUID();
        UUID id = UUID.randomUUID();
        List<UUID> sources = List.of(UUID.randomUUID(), UUID.randomUUID());
        CommonReferenceAnalysis analysis = CommonReferenceAnalysis.builder().commonAnalysisId(id).userId(user)
                .sourceIds(sources).idempotencyKey("reference-ideation:key")
                .contractVersion(CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1).build();
        analysis.markAnalyzing();
        CommonReferenceAnalysisDispatch dispatch = CommonReferenceAnalysisDispatch.pending(
                id, user, "reference-ideation:key", "hash", "workflow", Map.of());
        dispatch.markDispatching(java.time.LocalDateTime.now());
        dispatch.markDispatched("run-1", java.time.LocalDateTime.now());
        given(commonRepository.findByCommonAnalysisIdAndUserIdForUpdate(id, user)).willReturn(Optional.of(analysis));
        given(dispatchRepository.findByCommonAnalysisIdForUpdate(id)).willReturn(Optional.of(dispatch));

        ReferenceIdeationService service = new ReferenceIdeationService(commonRepository, lineageRepository,
                dispatchRepository, referenceRepository, dispatchService, thumbnailStorageService,
                new ReferenceIdeationContractValidator(), accountLifecycleFence, creditService, creditCostPolicy,
                creditEventRepository);

        assertThatThrownBy(() -> service.recordIdeationFailure(user, id, "INTERNAL", "workflow", "stale-run", "hash"))
                .isInstanceOf(com.java.bukae.exception.BusinessException.class);
        assertThat(service.recordIdeationFailure(user, id, "INTERNAL", "workflow", "run-1", "hash").status())
                .isEqualTo(CommonReferenceAnalysisStatus.FAILED);
    }

    @Test
    void completionSettlesTheRecordedReservationWithoutRepricingAfterConfigChange() {
        UUID user = UUID.randomUUID();
        UUID id = UUID.randomUUID();
        List<UUID> sources = List.of(UUID.randomUUID(), UUID.randomUUID());
        CommonReferenceAnalysis analysis = CommonReferenceAnalysis.builder().commonAnalysisId(id).userId(user)
                .sourceIds(sources).idempotencyKey("reference-ideation:key")
                .contractVersion(CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1).build();
        analysis.markAnalyzing();
        CommonReferenceAnalysisDispatch dispatch = CommonReferenceAnalysisDispatch.pending(
                id, user, "reference-ideation:key", "hash", "workflow", Map.of());
        dispatch.markDispatching(java.time.LocalDateTime.now());
        dispatch.markDispatched("run-1", java.time.LocalDateTime.now());
        CreditEvent reservation = CreditEvent.builder()
                .eventId(UUID.randomUUID()).userId(user).eventType(CreditEventType.RESERVATION)
                .status(CreditEventStatus.RESERVED).requestedAmount(200L).balanceSnapshot(2_800L)
                .idempotencyKey("reservation:" + id).referenceId(id)
                .description("reference ideation creation").build();
        given(commonRepository.findByCommonAnalysisIdAndUserIdForUpdate(id, user)).willReturn(Optional.of(analysis));
        given(dispatchRepository.findByCommonAnalysisIdForUpdate(id)).willReturn(Optional.of(dispatch));
        given(creditEventRepository.findByReferenceIdAndEventType(id, CreditEventType.RESERVATION))
                .willReturn(Optional.of(reservation));
        CreditEvent settled = CreditEvent.builder()
                .eventId(reservation.getEventId()).userId(user).eventType(CreditEventType.RESERVATION)
                .status(CreditEventStatus.SETTLED).requestedAmount(200L).committedAmount(200L)
                .releasedAmount(0L).balanceSnapshot(2_800L).idempotencyKey(reservation.getIdempotencyKey())
                .referenceId(id).description(reservation.getDescription())
                .settlementReason(com.java.bukae.user.entity.credit.CreditSettlementReason.SUCCESS)
                .build();
        given(creditService.commitCredit(id)).willReturn(settled);

        ReferenceIdeationService service = new ReferenceIdeationService(commonRepository, lineageRepository,
                dispatchRepository, referenceRepository, dispatchService, thumbnailStorageService,
                new ReferenceIdeationContractValidator(), accountLifecycleFence, creditService, creditCostPolicy,
                creditEventRepository);

        assertThat(service.persistIdeationResult(user, id, result(sources), "workflow", "run-1", "hash").status())
                .isEqualTo(CommonReferenceAnalysisStatus.COMPLETED);
        verify(creditService).commitCredit(id);
        verifyNoInteractions(creditCostPolicy);
    }

    private Map<String, Object> result(List<UUID> ids) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("schemaVersion", "reference-ideation.v1");
        result.put("ideas", List.of(
                transfer(ids.get(0), ids.get(1)), transfer(ids.get(1), ids.get(0)),
                Map.of("type", "FRAMEWORK_APPLICATION", "title", "프레임", "direction", "방향",
                        "frameworkExplanation", "설명", "sourceApplications", Map.of("a", "A", "b", "B"),
                        "expansionExplanation", "확장", "expansionExample", "예시",
                        "contentExample", Map.of("title", "콘텐츠", "developmentExplanation", "전개"), "derivationSummary", "도출"),
                Map.of("type", "FORMAT_CREATION", "title", "포맷", "direction", "방향",
                        "sourcePrincipleExplanation", "원리", "newFormatExplanation", "새 포맷",
                        "applicationExamples", List.of("1", "2", "3", "4"), "sharedDevelopmentExplanation", "공통",
                        "hookExample", "후킹", "derivationSummary", "도출")));
        return result;
    }

    private Map<String, Object> transfer(UUID topic, UUID style) {
        return Map.of("type", "TOPIC_STYLE_TRANSFER", "topicSourceId", topic, "styleSourceId", style,
                "title", "제목", "direction", "방향", "explanation", "설명", "productionExample", "제작",
                "hookExample", "후킹", "derivationSummary", "도출");
    }
}
