package com.java.bukae.project.ideation;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.dto.request.ReferenceArtifactUnlockRequest;
import com.java.bukae.project.entity.CommonReferenceAnalysis;
import com.java.bukae.project.entity.CommonReferenceAnalysisStatus;
import com.java.bukae.project.repository.CommonReferenceAnalysisRepository;
import com.java.bukae.user.entity.credit.CreditEvent;
import com.java.bukae.user.entity.credit.CreditEventStatus;
import com.java.bukae.user.entity.credit.CreditEventType;
import com.java.bukae.user.repository.credit.CreditEventRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.credit.CreditCostPolicy;
import com.java.bukae.user.service.credit.CreditLedgerService;
import com.java.bukae.user.service.credit.CreditService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ReferenceIdeationArtifactUnlockServiceTest {
    @Mock CommonReferenceAnalysisRepository commonRepository;
    @Mock ReferenceIdeationContractValidator validator;
    @Mock CreditCostPolicy creditCostPolicy;
    @Mock CreditEventRepository creditEventRepository;
    @Mock CreditLedgerService creditLedgerService;
    @Mock CreditService creditService;
    @Mock AccountLifecycleFence accountLifecycleFence;
    @InjectMocks ReferenceIdeationArtifactUnlockService service;

    @Test
    void promptAndReport_areIndependentEntitlements() {
        UUID userId = UUID.randomUUID();
        CommonReferenceAnalysis analysis = completed(userId);
        given(commonRepository.findByCommonAnalysisIdAndUserIdForUpdate(analysis.getCommonAnalysisId(), userId))
                .willReturn(Optional.of(analysis));
        given(creditEventRepository.findByIdempotencyKey(any())).willReturn(Optional.empty());
        given(creditCostPolicy.referencePromptUnlockCost()).willReturn(200L);
        given(creditCostPolicy.referenceReportUnlockCost()).willReturn(100L);
        given(creditService.getBalance(userId)).willReturn(800L, 700L);
        given(commonRepository.save(any())).willAnswer(invocation -> invocation.getArgument(0));

        var prompt = service.unlockArtifact(userId, analysis.getCommonAnalysisId(),
                new ReferenceArtifactUnlockRequest(ReferenceArtifactUnlockRequest.ArtifactType.PROMPT), "prompt-key");
        var report = service.unlockArtifact(userId, analysis.getCommonAnalysisId(),
                new ReferenceArtifactUnlockRequest(ReferenceArtifactUnlockRequest.ArtifactType.REPORT), "report-key");

        assertThat(prompt.chargedNow()).isTrue();
        assertThat(prompt.promptUnlocked()).isTrue();
        assertThat(prompt.reportUnlocked()).isFalse();
        assertThat(report.chargedNow()).isTrue();
        assertThat(report.promptUnlocked()).isTrue();
        assertThat(report.reportUnlocked()).isTrue();
        verify(creditLedgerService).reserve(eq(userId), eq(200L), eq("prompt-key"), any(),
                eq("Reference ideation artifact unlock: PROMPT"));
        verify(creditLedgerService).reserve(eq(userId), eq(100L), eq("report-key"), any(),
                eq("Reference ideation artifact unlock: REPORT"));
    }

    @Test
    void malformedCompletedResult_isUnavailableAndNeverCharges() {
        UUID userId = UUID.randomUUID();
        CommonReferenceAnalysis analysis = completed(userId);
        given(commonRepository.findByCommonAnalysisIdAndUserIdForUpdate(analysis.getCommonAnalysisId(), userId))
                .willReturn(Optional.of(analysis));
        org.mockito.Mockito.doThrow(new IllegalArgumentException("invalid"))
                .when(validator).validateBoundResult(any(), eq(analysis.getSourceIds()));

        assertThatThrownBy(() -> service.unlockArtifact(userId, analysis.getCommonAnalysisId(),
                new ReferenceArtifactUnlockRequest(ReferenceArtifactUnlockRequest.ArtifactType.PROMPT), "invalid-result"))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.REFERENCE_IDEATION_RESULT_UNAVAILABLE));
        verify(creditEventRepository, never()).lockIdempotencyKey(any());
        verify(creditLedgerService, never()).reserve(any(), any(Long.class), any(), any(), any());
    }

    @Test
    void missingForeignAndLegacyIdeations_areNotFound() {
        UUID userId = UUID.randomUUID();
        UUID id = UUID.randomUUID();
        given(commonRepository.findByCommonAnalysisIdAndUserIdForUpdate(id, userId)).willReturn(Optional.empty());
        assertError(userId, id, "missing", ErrorCode.REFERENCE_IDEATION_NOT_FOUND);

        CommonReferenceAnalysis legacy = CommonReferenceAnalysis.create(userId,
                List.of(UUID.randomUUID(), UUID.randomUUID()), "legacy", "legacy-key");
        ReflectionTestUtils.setField(legacy, "commonAnalysisId", id);
        given(commonRepository.findByCommonAnalysisIdAndUserIdForUpdate(id, userId)).willReturn(Optional.of(legacy));
        assertError(userId, id, "legacy", ErrorCode.REFERENCE_IDEATION_NOT_FOUND);
    }

    @Test
    void nonCompletedIdeation_isResultUnavailable() {
        UUID userId = UUID.randomUUID();
        CommonReferenceAnalysis analysis = ideation(userId);
        given(commonRepository.findByCommonAnalysisIdAndUserIdForUpdate(analysis.getCommonAnalysisId(), userId))
                .willReturn(Optional.of(analysis));
        assertError(userId, analysis.getCommonAnalysisId(), "queued", ErrorCode.REFERENCE_IDEATION_RESULT_UNAVAILABLE);
        verify(creditEventRepository, never()).lockIdempotencyKey(any());
    }

    @Test
    void invalidIdempotencyKey_isC001() {
        UUID userId = UUID.randomUUID();
        UUID id = UUID.randomUUID();
        assertError(userId, id, "  ", ErrorCode.INVALID_INPUT_VALUE);
        assertError(userId, id, "k".repeat(129), ErrorCode.INVALID_INPUT_VALUE);
        verifyNoInteractions(accountLifecycleFence, commonRepository);
    }

    @Test
    void alreadyUnlocked_isFreeForSameAndNewKey() {
        UUID userId = UUID.randomUUID();
        CommonReferenceAnalysis analysis = completed(userId);
        analysis.unlockPrompt(java.time.LocalDateTime.now());
        given(commonRepository.findByCommonAnalysisIdAndUserIdForUpdate(analysis.getCommonAnalysisId(), userId))
                .willReturn(Optional.of(analysis));
        given(creditEventRepository.findByIdempotencyKey(any())).willReturn(Optional.empty());
        given(creditService.getBalance(userId)).willReturn(800L, 800L);

        var sameKey = service.unlockArtifact(userId, analysis.getCommonAnalysisId(), unlockPrompt(), "replay");
        var newKey = service.unlockArtifact(userId, analysis.getCommonAnalysisId(), unlockPrompt(), "new-key");
        assertThat(sameKey.chargedNow()).isFalse();
        assertThat(sameKey.idempotentReplay()).isTrue();
        assertThat(newKey.chargedNow()).isFalse();
        assertThat(newKey.idempotentReplay()).isTrue();
        verify(creditLedgerService, never()).reserve(any(), any(Long.class), any(), any(), any());
        verify(creditLedgerService, never()).settle(any(), any(Long.class));
    }

    @Test
    void conflictingExistingEvent_isP004BeforeAlreadyUnlockedFreePath() {
        UUID userId = UUID.randomUUID();
        CommonReferenceAnalysis analysis = completed(userId);
        analysis.unlockPrompt(java.time.LocalDateTime.now());
        String key = "conflict";
        CreditEvent existing = CreditEvent.builder()
                .eventId(UUID.randomUUID()).userId(UUID.randomUUID()).eventType(CreditEventType.RESERVATION)
                .status(CreditEventStatus.SETTLED).requestedAmount(200L).balanceSnapshot(800L)
                .idempotencyKey(key).referenceId(UUID.randomUUID()).description("other").build();
        given(commonRepository.findByCommonAnalysisIdAndUserIdForUpdate(analysis.getCommonAnalysisId(), userId))
                .willReturn(Optional.of(analysis));
        given(creditCostPolicy.referencePromptUnlockCost()).willReturn(200L);
        given(creditEventRepository.findByIdempotencyKey(key)).willReturn(Optional.of(existing));
        assertError(userId, analysis.getCommonAnalysisId(), key, ErrorCode.CREDIT_IDEMPOTENCY_CONFLICT);
        verify(creditLedgerService, never()).reserve(any(), any(Long.class), any(), any(), any());
    }

    @Test
    void insufficientCredits_neverSetUnlockFlag() {
        UUID userId = UUID.randomUUID();
        CommonReferenceAnalysis analysis = completed(userId);
        given(commonRepository.findByCommonAnalysisIdAndUserIdForUpdate(analysis.getCommonAnalysisId(), userId))
                .willReturn(Optional.of(analysis));
        given(creditCostPolicy.referencePromptUnlockCost()).willReturn(200L);
        given(creditEventRepository.findByIdempotencyKey("insufficient")).willReturn(Optional.empty());
        org.mockito.Mockito.doThrow(new BusinessException(ErrorCode.INSUFFICIENT_CREDIT))
                .when(creditLedgerService).reserve(eq(userId), eq(200L), eq("insufficient"), any(), any());

        assertError(userId, analysis.getCommonAnalysisId(), "insufficient", ErrorCode.INSUFFICIENT_CREDIT);
        assertThat(analysis.isPromptUnlocked()).isFalse();
        verify(creditLedgerService, never()).settle(any(), any(Long.class));
        verify(commonRepository, never()).save(any());
    }

    private CommonReferenceAnalysis completed(UUID userId) {
        CommonReferenceAnalysis analysis = ideation(userId);
        analysis.complete(Map.of("schemaVersion", "reference-ideation.v1"));
        assertThat(analysis.getStatus()).isEqualTo(CommonReferenceAnalysisStatus.COMPLETED);
        return analysis;
    }

    private CommonReferenceAnalysis ideation(UUID userId) {
        CommonReferenceAnalysis analysis = CommonReferenceAnalysis.createReferenceIdeation(
                userId, List.of(UUID.randomUUID(), UUID.randomUUID()), "ideation");
        ReflectionTestUtils.setField(analysis, "commonAnalysisId", UUID.randomUUID());
        return analysis;
    }

    private ReferenceArtifactUnlockRequest unlockPrompt() {
        return new ReferenceArtifactUnlockRequest(ReferenceArtifactUnlockRequest.ArtifactType.PROMPT);
    }

    private void assertError(UUID userId, UUID id, String key, ErrorCode code) {
        assertThatThrownBy(() -> service.unlockArtifact(userId, id, unlockPrompt(), key))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo(code));
    }
}
