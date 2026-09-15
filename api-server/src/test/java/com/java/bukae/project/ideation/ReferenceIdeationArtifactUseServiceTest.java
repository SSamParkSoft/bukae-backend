package com.java.bukae.project.ideation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.project.dto.request.ReferenceArtifactUseRequest;
import com.java.bukae.project.entity.CommonReferenceAnalysis;
import com.java.bukae.project.repository.CommonReferenceAnalysisRepository;
import com.java.bukae.user.entity.plan.PlanOperationType;
import com.java.bukae.user.entity.plan.PlanResourceType;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.plan.PlanAccessService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ReferenceIdeationArtifactUseServiceTest {
    @Mock CommonReferenceAnalysisRepository repository;
    @Mock PlanAccessService planAccessService;
    @Mock AccountLifecycleFence accountLifecycleFence;
    @Spy ReferenceIdeationContractValidator validator = new ReferenceIdeationContractValidator();
    @InjectMocks ReferenceIdeationArtifactUseService service;

    @Test
    void completedOwnedArtifactUseRecordsPlanAction() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID ideationId = UUID.randomUUID();
        List<UUID> sources = List.of(
                UUID.fromString("11111111-1111-4111-8111-111111111111"),
                UUID.fromString("22222222-2222-4222-8222-222222222222"));
        CommonReferenceAnalysis analysis = CommonReferenceAnalysis.createReferenceIdeation(userId, sources, "key");
        ReflectionTestUtils.setField(analysis, "commonAnalysisId", ideationId);
        analysis.markAnalyzing();
        try (InputStream input = getClass().getResourceAsStream(
                "/contracts/reference-ideation-public-v1/fixtures/response-completed.json")) {
            Map<String, Object> fixture = new ObjectMapper().readValue(input, Map.class);
            analysis.complete((Map<String, Object>) fixture.get("result"));
        }
        org.mockito.BDDMockito.given(repository.findByCommonAnalysisIdAndUserIdForUpdate(ideationId, userId))
                .willReturn(Optional.of(analysis));

        var response = service.useArtifact(userId, ideationId,
                new ReferenceArtifactUseRequest(ReferenceArtifactUseRequest.ArtifactType.REPORT), "use-key");

        assertThat(response.commonAnalysisId()).isEqualTo(ideationId);
        assertThat(response.allowed()).isTrue();
        verify(planAccessService).recordArtifactUse(userId, PlanResourceType.IDEATION,
                ideationId, PlanOperationType.PDF_DOWNLOAD, "use-key");
    }
}
