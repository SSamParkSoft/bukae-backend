package com.java.bukae.project.service;

import com.java.bukae.project.persistence.PersistenceTimeBudget;

import com.java.bukae.project.ReferenceAnalysisV3Fixture;
import com.java.bukae.project.dto.request.ReferenceArtifactUseRequest;
import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.repository.ReferenceAnalysisRepository;
import com.java.bukae.user.entity.plan.PlanOperationType;
import com.java.bukae.user.entity.plan.PlanResourceType;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.plan.PlanAccessService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ReferenceArtifactUseServiceTest {
    @Mock private PersistenceTimeBudget persistenceTimeBudget;
    @Mock ReferenceAnalysisRepository referenceAnalysisRepository;
    @Mock com.java.bukae.project.repository.CommonReferenceAnalysisRepository commonReferenceAnalysisRepository;
    @Mock com.java.bukae.project.repository.ReferencePromptRepository referencePromptRepository;
    @Mock com.java.bukae.project.repository.ReferenceCategoryRepository referenceCategoryRepository;
    @Mock com.java.bukae.project.repository.ReferenceCleanupReceiptRepository referenceCleanupReceiptRepository;
    @Mock AccountLifecycleFence accountLifecycleFence;
    @Mock PlanAccessService planAccessService;
    @Mock ReferenceAnalysisDispatchService dispatchService;
    @InjectMocks ReferenceIntelligenceService service;

    @Test
    void completedOwnedArtifactUseRecordsPlanAction() {
        UUID userId = UUID.randomUUID();
        UUID analysisId = UUID.randomUUID();
        ReferenceAnalysis analysis = ReferenceAnalysis.create(userId, UUID.randomUUID(),
                "https://youtu.be/video", "YOUTUBE", "video", null, null, "key", Set.of());
        ReflectionTestUtils.setField(analysis, "referenceAnalysisId", analysisId);
        analysis.authorizeMetadata(60, List.of());
        analysis.complete(ReferenceAnalysisV3Fixture.result(new BigDecimal("60.000")));
        org.mockito.BDDMockito.given(referenceAnalysisRepository
                .findByReferenceAnalysisIdAndUserIdForUpdate(analysisId, userId)).willReturn(Optional.of(analysis));

        var response = service.useArtifact(userId, analysisId,
                new ReferenceArtifactUseRequest(ReferenceArtifactUseRequest.ArtifactType.PROMPT), "use-key");

        assertThat(response.allowed()).isTrue();
        verify(planAccessService).recordArtifactUse(userId, PlanResourceType.REFERENCE_ANALYSIS,
                analysisId, PlanOperationType.PROMPT_COPY, "use-key");
    }
}
