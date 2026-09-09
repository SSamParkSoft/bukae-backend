package com.java.bukae.project.ideation;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.dto.request.ReferenceArtifactUnlockRequest;
import com.java.bukae.project.entity.CommonReferenceAnalysis;
import com.java.bukae.project.entity.CommonReferenceAnalysisStatus;
import com.java.bukae.project.repository.CommonReferenceAnalysisRepository;
import com.java.bukae.user.entity.credit.CreditEvent;
import com.java.bukae.user.repository.credit.CreditEventRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.credit.CreditCostPolicy;
import com.java.bukae.user.service.credit.CreditLedgerService;
import com.java.bukae.user.service.credit.CreditService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ReferenceIdeationArtifactUnlockService {
    private final CommonReferenceAnalysisRepository commonRepository;
    private final ReferenceIdeationContractValidator validator;
    private final CreditCostPolicy creditCostPolicy;
    private final CreditEventRepository creditEventRepository;
    private final CreditLedgerService creditLedgerService;
    private final CreditService creditService;
    private final AccountLifecycleFence accountLifecycleFence;

    @Transactional
    public ReferenceIdeationArtifactUnlockResponse unlockArtifact(
            UUID userId,
            UUID referenceIdeationId,
            ReferenceArtifactUnlockRequest request,
            String idempotencyKey
    ) {
        if (userId == null) throw new BusinessException(ErrorCode.LOGIN_REQUIRED);
        String key = requireIdempotencyKey(idempotencyKey);
        if (request == null || request.artifactType() == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        ReferenceArtifactUnlockRequest.ArtifactType artifactType = request.artifactType();
        accountLifecycleFence.lockActive(userId);
        CommonReferenceAnalysis analysis = commonRepository
                .findByCommonAnalysisIdAndUserIdForUpdate(referenceIdeationId, userId)
                .filter(value -> CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1.equals(value.getContractVersion()))
                .orElseThrow(() -> new BusinessException(ErrorCode.REFERENCE_IDEATION_NOT_FOUND));
        if (analysis.getStatus() != CommonReferenceAnalysisStatus.COMPLETED
                || analysis.getResultPayload() == null) {
            throw new BusinessException(ErrorCode.REFERENCE_IDEATION_RESULT_UNAVAILABLE);
        }
        try {
            validator.validateBoundResult(analysis.getResultPayload(), analysis.getSourceIds());
        } catch (RuntimeException invalidResult) {
            throw new BusinessException(ErrorCode.REFERENCE_IDEATION_RESULT_UNAVAILABLE);
        }

        long cost = artifactType == ReferenceArtifactUnlockRequest.ArtifactType.PROMPT
                ? creditCostPolicy.referencePromptUnlockCost()
                : creditCostPolicy.referenceReportUnlockCost();
        UUID ledgerReferenceId = artifactReferenceId(referenceIdeationId, artifactType);
        String description = "Reference ideation artifact unlock: " + artifactType.name();
        creditEventRepository.lockIdempotencyKey(key);
        CreditEvent existing = creditEventRepository.findByIdempotencyKey(key).orElse(null);
        if (existing != null && (!userId.equals(existing.getUserId())
                || !existing.getRequestedAmount().equals(cost)
                || !ledgerReferenceId.equals(existing.getReferenceId())
                || !description.equals(existing.getDescription()))) {
            throw new BusinessException(ErrorCode.CREDIT_IDEMPOTENCY_CONFLICT);
        }
        boolean alreadyUnlocked = artifactType == ReferenceArtifactUnlockRequest.ArtifactType.PROMPT
                ? analysis.isPromptUnlocked() : analysis.isReportUnlocked();
        if (alreadyUnlocked) {
            return unlockResponse(analysis, artifactType, false, 0L, creditService.getBalance(userId), true);
        }
        if (existing == null) {
            creditLedgerService.reserve(userId, cost, key, ledgerReferenceId, description);
            creditLedgerService.settle(ledgerReferenceId, cost);
        } else {
            creditLedgerService.settle(ledgerReferenceId, cost);
        }
        LocalDateTime unlockedAt = LocalDateTime.now();
        if (artifactType == ReferenceArtifactUnlockRequest.ArtifactType.PROMPT) {
            analysis.unlockPrompt(unlockedAt);
        } else {
            analysis.unlockReport(unlockedAt);
        }
        commonRepository.save(analysis);
        return unlockResponse(analysis, artifactType, true, cost, creditService.getBalance(userId), false);
    }

    private static UUID artifactReferenceId(UUID referenceIdeationId,
                                            ReferenceArtifactUnlockRequest.ArtifactType artifactType) {
        return UUID.nameUUIDFromBytes(("reference-ideation-artifact:v1:" + referenceIdeationId + ":" + artifactType.name())
                .getBytes(StandardCharsets.UTF_8));
    }

    private ReferenceIdeationArtifactUnlockResponse unlockResponse(
            CommonReferenceAnalysis analysis,
            ReferenceArtifactUnlockRequest.ArtifactType artifactType,
            boolean chargedNow,
            long chargedCredits,
            long remainingBalance,
            boolean idempotentReplay
    ) {
        return new ReferenceIdeationArtifactUnlockResponse(
                analysis.getCommonAnalysisId(), artifactType, true, chargedNow, chargedCredits,
                remainingBalance, analysis.isPromptUnlocked(), analysis.isReportUnlocked(), idempotentReplay);
    }

    private String requireIdempotencyKey(String value) {
        if (!StringUtils.hasText(value) || value.trim().length() > 128) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        return value.trim();
    }
}
