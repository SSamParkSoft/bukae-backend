package com.java.bukae.project.service;

import com.java.bukae.project.persistence.PersistenceTimeBudget;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.entity.CommonReferenceAnalysis;
import com.java.bukae.project.repository.CommonReferenceAnalysisRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class CommonReferenceAnalysisServiceTest {
    @Mock private PersistenceTimeBudget persistenceTimeBudget;

    @Mock private CommonReferenceAnalysisRepository commonRepository;
    @Mock private CommonReferenceThumbnailAssembler thumbnailAssembler;
    @Mock private com.java.bukae.user.service.account.AccountLifecycleFence accountLifecycleFence;
    @Mock private com.java.bukae.user.service.plan.PlanAccessService planAccessService;

    @Test
    void markAnalyzingRejectsRetiredCommonContractBeforeMutation() {
        UUID userId = UUID.randomUUID();
        UUID analysisId = UUID.randomUUID();
        CommonReferenceAnalysis legacy = CommonReferenceAnalysis.create(
                userId, List.of(UUID.randomUUID(), UUID.randomUUID()), null, "legacy");
        given(commonRepository.findByCommonAnalysisIdAndUserIdForUpdate(analysisId, userId))
                .willReturn(Optional.of(legacy));
        CommonReferenceAnalysisService service = new CommonReferenceAnalysisService(
                commonRepository, thumbnailAssembler, accountLifecycleFence, planAccessService, persistenceTimeBudget);

        assertThatThrownBy(() -> service.markAnalyzing(userId, analysisId))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> org.assertj.core.api.Assertions.assertThat(error.getErrorCode())
                                .isEqualTo(ErrorCode.COMMON_INTERNAL));
        verify(thumbnailAssembler, never()).assemble(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }
}
