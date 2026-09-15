package com.java.bukae.project.ideation;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.dto.request.ReferenceArtifactUseRequest;
import com.java.bukae.project.entity.CommonReferenceAnalysis;
import com.java.bukae.project.entity.CommonReferenceAnalysisStatus;
import com.java.bukae.project.repository.CommonReferenceAnalysisRepository;
import com.java.bukae.user.entity.plan.PlanOperationType;
import com.java.bukae.user.entity.plan.PlanResourceType;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.plan.PlanAccessService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ReferenceIdeationArtifactUseService {
    private final CommonReferenceAnalysisRepository commonRepository;
    private final ReferenceIdeationContractValidator validator;
    private final PlanAccessService planAccessService;
    private final AccountLifecycleFence accountLifecycleFence;

    @Transactional
    public ReferenceIdeationArtifactUseResponse useArtifact(
            UUID userId,
            UUID commonAnalysisId,
            ReferenceArtifactUseRequest request,
            String idempotencyKey
    ) {
        if (userId == null) throw new BusinessException(ErrorCode.LOGIN_REQUIRED);
        String key = requireIdempotencyKey(idempotencyKey);
        if (request == null || request.artifactType() == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        accountLifecycleFence.requireActiveForAccountMutation(userId);
        CommonReferenceAnalysis analysis = commonRepository
                .findByCommonAnalysisIdAndUserIdForUpdate(commonAnalysisId, userId)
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

        PlanOperationType action = request.artifactType() == ReferenceArtifactUseRequest.ArtifactType.PROMPT
                ? PlanOperationType.PROMPT_COPY
                : PlanOperationType.PDF_DOWNLOAD;
        planAccessService.recordArtifactUse(userId, PlanResourceType.IDEATION, commonAnalysisId, action, key);
        return new ReferenceIdeationArtifactUseResponse(commonAnalysisId, request.artifactType(), true);
    }

    private String requireIdempotencyKey(String value) {
        if (!StringUtils.hasText(value) || value.trim().length() > 128) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        return value.trim();
    }
}
