package com.java.bukae.project.service;

import com.java.bukae.project.ReferenceAnalysisV3Fixture;
import com.java.bukae.project.dto.request.ReferenceArtifactUnlockRequest;
import com.java.bukae.project.dto.response.ReferenceArtifactUnlockResponse;
import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import com.java.bukae.project.repository.CommonReferenceAnalysisRepository;
import com.java.bukae.project.repository.ReferenceAnalysisRepository;
import com.java.bukae.project.repository.ReferenceCategoryRepository;
import com.java.bukae.project.repository.ReferenceCleanupReceiptRepository;
import com.java.bukae.project.repository.ReferencePromptRepository;
import com.java.bukae.user.entity.credit.CreditEvent;
import com.java.bukae.user.repository.account.UserRepository;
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

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ReferenceArtifactUnlockServiceTest {

    @Mock private ReferenceAnalysisRepository referenceAnalysisRepository;
    @Mock private CommonReferenceAnalysisRepository commonReferenceAnalysisRepository;
    @Mock private ReferencePromptRepository referencePromptRepository;
    @Mock private ReferenceCategoryRepository referenceCategoryRepository;
    @Mock private ReferenceCleanupReceiptRepository referenceCleanupReceiptRepository;
    @Mock private UserRepository userRepository;
    @Mock private CreditService creditService;
    @Mock private CreditLedgerService creditLedgerService;
    @Mock private CreditEventRepository creditEventRepository;
    @Mock private AccountLifecycleFence accountLifecycleFence;
    @Mock private CreditCostPolicy creditCostPolicy;
    @Mock private ReferenceAnalysisDispatchService referenceAnalysisDispatchService;

    @InjectMocks private ReferenceIntelligenceService service;

    @Test
    void promptAndReport_areIndependentFirstUseEntitlements() {
        UUID userId = UUID.randomUUID();
        ReferenceAnalysis analysis = completedAnalysis(userId);
        given(referenceAnalysisRepository.findByReferenceAnalysisIdAndUserIdForUpdate(
                analysis.getReferenceAnalysisId(), userId)).willReturn(Optional.of(analysis));
        given(referenceAnalysisRepository.save(any())).willAnswer(invocation -> invocation.getArgument(0));
        given(creditEventRepository.findByIdempotencyKey(any())).willReturn(Optional.empty());
        given(creditCostPolicy.referencePromptUnlockCost()).willReturn(200L);
        given(creditCostPolicy.referenceReportUnlockCost()).willReturn(100L);
        given(creditService.getBalance(userId)).willReturn(2800L, 2700L);

        ReferenceArtifactUnlockResponse prompt = service.unlockArtifact(userId, analysis.getReferenceAnalysisId(),
                new ReferenceArtifactUnlockRequest(ReferenceArtifactUnlockRequest.ArtifactType.PROMPT),
                "00000000-0000-0000-0000-000000000001");
        ReferenceArtifactUnlockResponse report = service.unlockArtifact(userId, analysis.getReferenceAnalysisId(),
                new ReferenceArtifactUnlockRequest(ReferenceArtifactUnlockRequest.ArtifactType.REPORT),
                "00000000-0000-0000-0000-000000000002");

        assertThat(prompt.chargedNow()).isTrue();
        assertThat(prompt.chargedCredits()).isEqualTo(200L);
        assertThat(prompt.promptUnlocked()).isTrue();
        assertThat(prompt.reportUnlocked()).isFalse();
        assertThat(report.chargedNow()).isTrue();
        assertThat(report.chargedCredits()).isEqualTo(100L);
        assertThat(report.promptUnlocked()).isTrue();
        assertThat(report.reportUnlocked()).isTrue();
        verify(creditLedgerService).reserve(eq(userId), eq(200L), eq("00000000-0000-0000-0000-000000000001"), any(), eq("Reference artifact unlock: PROMPT"));
        verify(creditLedgerService).reserve(eq(userId), eq(100L), eq("00000000-0000-0000-0000-000000000002"), any(), eq("Reference artifact unlock: REPORT"));
    }

    @Test
    void alreadyUnlocked_newKey_isFreeAndSameKeyConflictIsChecked() {
        UUID userId = UUID.randomUUID();
        ReferenceAnalysis analysis = completedAnalysis(userId);
        analysis.unlockPrompt(java.time.LocalDateTime.now());
        given(referenceAnalysisRepository.findByReferenceAnalysisIdAndUserIdForUpdate(
                analysis.getReferenceAnalysisId(), userId)).willReturn(Optional.of(analysis));
        given(creditEventRepository.findByIdempotencyKey(any())).willReturn(Optional.empty());
        given(creditService.getBalance(userId)).willReturn(2800L);

        ReferenceArtifactUnlockResponse response = service.unlockArtifact(userId, analysis.getReferenceAnalysisId(),
                new ReferenceArtifactUnlockRequest(ReferenceArtifactUnlockRequest.ArtifactType.PROMPT),
                "00000000-0000-0000-0000-000000000003");

        assertThat(response.chargedNow()).isFalse();
        assertThat(response.chargedCredits()).isZero();
        assertThat(response.idempotentReplay()).isTrue();
        verify(creditLedgerService, never()).reserve(any(), any(Long.class), any(), any(), any());
    }

    private ReferenceAnalysis completedAnalysis(UUID userId) {
        ReferenceAnalysis analysis = ReferenceAnalysis.create(
                userId, UUID.randomUUID(), "https://youtu.be/video", "YOUTUBE", "video",
                "title", null, "unlock-" + UUID.randomUUID(), Set.of());
        analysis.authorizeMetadata(120, List.of());
        analysis.markPersisting();
        analysis.complete(ReferenceAnalysisV3Fixture.result(new java.math.BigDecimal("120")));
        assertThat(analysis.getStatus()).isEqualTo(ReferenceAnalysisStatus.COMPLETED);
        return analysis;
    }
}
