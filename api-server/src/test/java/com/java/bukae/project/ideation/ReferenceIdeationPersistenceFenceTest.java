package com.java.bukae.project.ideation;

import com.java.bukae.project.persistence.PersistenceTimeBudget;

import com.java.bukae.project.entity.CommonReferenceAnalysis;
import com.java.bukae.project.entity.CommonReferenceAnalysisDispatch;
import com.java.bukae.project.entity.CommonReferenceAnalysisStatus;
import com.java.bukae.project.repository.CommonReferenceAnalysisDispatchRepository;
import com.java.bukae.project.repository.CommonReferenceAnalysisLineageRepository;
import com.java.bukae.project.repository.CommonReferenceAnalysisRepository;
import com.java.bukae.project.repository.ReferenceAnalysisRepository;
import com.java.bukae.project.service.CommonReferenceAnalysisDispatchService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.plan.PlanAccessService;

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

@ExtendWith(MockitoExtension.class)
class ReferenceIdeationPersistenceFenceTest {
    @Mock private PersistenceTimeBudget persistenceTimeBudget;
    @Mock CommonReferenceAnalysisRepository commonRepository;
    @Mock CommonReferenceAnalysisLineageRepository lineageRepository;
    @Mock CommonReferenceAnalysisDispatchRepository dispatchRepository;
    @Mock ReferenceAnalysisRepository referenceRepository;
    @Mock CommonReferenceAnalysisDispatchService dispatchService;
    @Mock AccountLifecycleFence accountLifecycleFence;
    @Mock PlanAccessService planAccessService;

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
                dispatchRepository, referenceRepository, dispatchService,
                new ReferenceIdeationContractValidator(), accountLifecycleFence, planAccessService, persistenceTimeBudget);

        assertThatThrownBy(() -> service.persistIdeationResult(user, id, result(sources), dispatch.getWorkflowId(), "late-run", "hash"))
                .isInstanceOf(com.java.bukae.exception.BusinessException.class);
        assertThat(service.persistIdeationResult(user, id, result(sources), dispatch.getWorkflowId(), "run-1", "hash").status())
                .isEqualTo(CommonReferenceAnalysisStatus.COMPLETED);
        assertThatThrownBy(() -> service.persistIdeationResult(user, id, result(sources), dispatch.getWorkflowId(), "late-run", "hash"))
                .isInstanceOf(com.java.bukae.exception.BusinessException.class);
        verify(commonRepository, org.mockito.Mockito.times(3)).findByCommonAnalysisIdAndUserIdForUpdate(id, user);
        verify(dispatchRepository, org.mockito.Mockito.times(3)).findByCommonAnalysisIdForUpdate(id);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"INTERNAL", "KOREAN_NARRATIVE_REQUIRED",
            "MODEL_OUTPUT_INVALID", "PROVIDER_TEMPORARY_ERROR", "PROVIDER_RATE_LIMITED"})
    void failureCallbackIsFencedBeforeChangingAnIdeationStatus(String failureCode) {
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
                dispatchRepository, referenceRepository, dispatchService,
                new ReferenceIdeationContractValidator(), accountLifecycleFence, planAccessService, persistenceTimeBudget);

        assertThatThrownBy(() -> service.recordIdeationFailure(user, id, failureCode, "workflow", "stale-run", "hash"))
                .isInstanceOf(com.java.bukae.exception.BusinessException.class);
        assertThat(service.recordIdeationFailure(user, id, failureCode, "workflow", "run-1", "hash").status())
                .isEqualTo(CommonReferenceAnalysisStatus.FAILED);
        assertThat(service.persistIdeationResult(user, id, result(sources), "workflow", "run-1", "hash").status())
                .isEqualTo(CommonReferenceAnalysisStatus.FAILED);
        assertThat(analysis.getFailure().name()).isEqualTo(failureCode);
        verify(planAccessService).fail(user, id);
        verify(planAccessService, org.mockito.Mockito.never()).complete(user, id);
    }

    @Test
    void completionMarksTheAdmittedOperationSucceeded() {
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
                dispatchRepository, referenceRepository, dispatchService,
                new ReferenceIdeationContractValidator(), accountLifecycleFence, planAccessService, persistenceTimeBudget);

        assertThat(service.persistIdeationResult(user, id, result(sources), "workflow", "run-1", "hash").status())
                .isEqualTo(CommonReferenceAnalysisStatus.COMPLETED);
        verify(planAccessService).complete(user, id);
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
