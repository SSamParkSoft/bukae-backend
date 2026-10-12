package com.java.bukae.project.service;

import com.java.bukae.project.persistence.DbWriteBoundary;
import com.java.bukae.project.persistence.PersistenceTimeBudget;

import com.java.bukae.project.dto.response.CommonReferenceAnalysisResponse;
import com.java.bukae.project.dto.response.CommonReferenceAnalysisSelectedReferencesResponse;
import com.java.bukae.project.entity.CommonReferenceAnalysis;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.repository.CommonReferenceAnalysisRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.plan.PlanAccessService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class CommonReferenceAnalysisService {

    private final CommonReferenceAnalysisRepository commonRepository;
    private final CommonReferenceThumbnailAssembler thumbnailAssembler;
    private final AccountLifecycleFence accountLifecycleFence;
    private final PlanAccessService planAccessService;
    private final PersistenceTimeBudget persistenceTimeBudget;

    @Transactional(readOnly = true)
    public CommonReferenceAnalysisResponse getOwned(UUID userId, UUID id) {
        CommonReferenceAnalysis analysis = commonRepository.findByCommonAnalysisIdAndUserId(id, userId)
                .orElseThrow(() -> error(ErrorCode.COMMON_ITEM_NOT_FOUND));
        if (!CommonReferenceAnalysis.CONTRACT_VERSION_V3.equals(analysis.getContractVersion())) {
            throw error(ErrorCode.COMMON_ITEM_NOT_FOUND);
        }
        return response(analysis);
    }

    @Transactional(readOnly = true)
    public CommonReferenceAnalysisSelectedReferencesResponse getOwnedWithSelectedReferences(UUID userId, UUID id) {
        CommonReferenceAnalysis analysis = commonRepository.findByCommonAnalysisIdAndUserId(id, userId)
                .orElseThrow(() -> error(ErrorCode.COMMON_ITEM_NOT_FOUND));
        if (!CommonReferenceAnalysis.CONTRACT_VERSION_V3.equals(analysis.getContractVersion())) {
            throw error(ErrorCode.COMMON_ITEM_NOT_FOUND);
        }
        try {
            CommonReferenceThumbnailAssembler.CompletedPresentation presentation = thumbnailAssembler.assembleCompleted(
                    analysis.getUserId(), analysis.getCommonAnalysisId(), analysis.getSourceIds(), analysis.getStatus());
            return new CommonReferenceAnalysisSelectedReferencesResponse(
                    CommonReferenceAnalysisResponse.from(analysis, presentation.thumbnailMosaic()),
                    presentation.selectedReferences());
        } catch (IllegalStateException invalidLineage) {
            throw error(ErrorCode.COMMON_INTERNAL);
        }
    }

    @DbWriteBoundary
    @Transactional(timeout = PersistenceTimeBudget.TRANSACTION_TIMEOUT_SECONDS)
    public CommonReferenceAnalysisResponse markAnalyzing(UUID userId, UUID id) {
        persistenceTimeBudget.apply();
        accountLifecycleFence.requireActiveForAccountMutation(userId);
        CommonReferenceAnalysis analysis = ownedForUpdate(userId, id);
        if (!CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1.equals(analysis.getContractVersion())) {
            throw error(ErrorCode.COMMON_INTERNAL);
        }
        if (analysis.getStatus() == com.java.bukae.project.entity.CommonReferenceAnalysisStatus.COMPLETED
                || analysis.getStatus() == com.java.bukae.project.entity.CommonReferenceAnalysisStatus.FAILED
                || analysis.getStatus() == com.java.bukae.project.entity.CommonReferenceAnalysisStatus.EXPIRED) {
            return response(analysis);
        }
        planAccessService.requireAdmitted(userId, id);
        analysis.markAnalyzing();
        return response(analysis);
    }

    private CommonReferenceAnalysisResponse response(CommonReferenceAnalysis analysis) {
        return CommonReferenceAnalysisResponse.from(analysis, thumbnailAssembler.assemble(
                analysis.getUserId(), analysis.getCommonAnalysisId(), analysis.getSourceIds(), analysis.getStatus()));
    }

    private CommonReferenceAnalysis ownedForUpdate(UUID userId, UUID id) {
        return commonRepository.findByCommonAnalysisIdAndUserIdForUpdate(id, userId)
                .orElseThrow(() -> error(ErrorCode.COMMON_ITEM_NOT_FOUND));
    }

    private BusinessException error(ErrorCode code) { return new BusinessException(code); }
}
