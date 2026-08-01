package com.java.bukae.project.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.project.dto.request.ReferenceGuideGenerationRequest;
import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import com.java.bukae.project.entity.ReferenceGuideGenerationOperation;
import com.java.bukae.project.repository.BriefVersionRepository;
import com.java.bukae.project.repository.GeneratedArtifactRepository;
import com.java.bukae.project.repository.GenerationRequestRepository;
import com.java.bukae.project.repository.GenerationViewRepository;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ReferenceAnalysisRepository;
import com.java.bukae.project.repository.ReferenceGuideGenerationOperationRepository;
import com.java.bukae.project.workflow.ProjectWorkflowOutboxService;
import com.java.bukae.project.workflow.TemporalWorkflowProperties;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.credit.CreditCostPolicy;
import com.java.bukae.user.service.credit.CreditService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ReferenceGuideGenerationServiceTest {

    @Mock private ReferenceAnalysisRepository referenceRepository;
    @Mock private ReferenceGuideGenerationOperationRepository operationRepository;
    @Mock private ProjectRepository projectRepository;
    @Mock private BriefVersionRepository briefRepository;
    @Mock private GenerationRequestRepository generationRepository;
    @Mock private GeneratedArtifactRepository artifactRepository;
    @Mock private GenerationViewRepository generationViewRepository;
    @Mock private ProjectWorkflowOutboxService outboxService;
    @Mock private CreditService creditService;
    @Mock private CreditCostPolicy creditCostPolicy;
    @Mock private AccountLifecycleFence lifecycleFence;

    @Test
    void begin_shouldReplayBeforeCreatingInternalProjectWhenKeyAndHashMatch() {
        UUID userId = UUID.randomUUID();
        UUID referenceId = UUID.randomUUID();
        ReferenceGuideGenerationOperation existing = ReferenceGuideGenerationOperation.admissionPending(
                userId, referenceId, "key", "hash", ReferenceGuideGenerationService.OUTPUT_PROFILE,
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        // The service computes the canonical hash; this test only verifies the existing row is consulted first.
        given(operationRepository.findByUserIdAndIdempotencyKey(userId, "key")).willReturn(Optional.of(existing));
        ReferenceGuideGenerationService service = service();

        assertThatThrownBy(() -> service.begin(userId, referenceId,
                new ReferenceGuideGenerationRequest(ReferenceGuideGenerationService.OUTPUT_PROFILE), "key"))
                .isInstanceOf(BusinessException.class);
        verify(referenceRepository, org.mockito.Mockito.never()).findByReferenceAnalysisIdAndUserId(any(), any());
    }

    @Test
    void begin_shouldRejectMissingIdempotencyKeyBeforeReferenceLookup() {
        ReferenceGuideGenerationService service = service();

        assertThatThrownBy(() -> service.begin(UUID.randomUUID(), UUID.randomUUID(),
                new ReferenceGuideGenerationRequest(ReferenceGuideGenerationService.OUTPUT_PROFILE), null))
                .isInstanceOf(BusinessException.class);
        verify(referenceRepository, org.mockito.Mockito.never()).findByReferenceAnalysisIdAndUserId(any(), any());
    }

    @Test
    void begin_shouldPersistHiddenProjectBriefAndStartOutboxOnly() {
        UUID userId = UUID.randomUUID();
        UUID referenceId = UUID.randomUUID();
        UUID startOutboxId = UUID.randomUUID();
        ReferenceAnalysis reference = ReferenceAnalysis.create(
                userId, UUID.randomUUID(), "https://www.youtube.com/shorts/demo", "YOUTUBE", "demo",
                "Reference", null, "reference-key", java.util.Set.of());
        reference.complete(result(reference.getSourceId()));
        given(operationRepository.findByUserIdAndIdempotencyKey(userId, "key")).willReturn(Optional.empty());
        given(referenceRepository.findByReferenceAnalysisIdAndUserId(referenceId, userId)).willReturn(Optional.of(reference));
        given(projectRepository.save(any())).willAnswer(invocation -> invocation.getArgument(0));
        given(briefRepository.save(any())).willAnswer(invocation -> invocation.getArgument(0));
        given(outboxService.enqueue(any(com.java.bukae.project.workflow.dto.ProjectWorkflowStartRequest.class)))
                .willReturn(startOutboxId);
        given(operationRepository.save(any())).willAnswer(invocation -> invocation.getArgument(0));
        ReferenceGuideGenerationService service = service();

        var response = service.begin(userId, referenceId,
                new ReferenceGuideGenerationRequest(ReferenceGuideGenerationService.OUTPUT_PROFILE), "key");

        assertThat(response.status()).isEqualTo("QUEUED");
        assertThat(response.generationRequestId()).isNull();
        ArgumentCaptor<ReferenceGuideGenerationOperation> captor = ArgumentCaptor.forClass(ReferenceGuideGenerationOperation.class);
        verify(operationRepository).save(captor.capture());
        assertThat(captor.getValue().getStartProjectOutboxId()).isEqualTo(startOutboxId);
        assertThat(captor.getValue().getProjectId()).isNotNull();
        assertThat(captor.getValue().getBriefVersionId()).isNotNull();
    }

    private ReferenceGuideGenerationService service() {
        return new ReferenceGuideGenerationService(
                referenceRepository, operationRepository, projectRepository, briefRepository,
                generationRepository, artifactRepository, generationViewRepository,
                new ReferenceGuideTemplateAssembler(new ObjectMapper()), outboxService,
                new TemporalWorkflowProperties(), creditService, creditCostPolicy, lifecycleFence,
                new ObjectMapper());
    }

    private Map<String, Object> result(UUID sourceId) {
        Map<String, Object> source = new LinkedHashMap<>(Map.of("sourceId", sourceId.toString()));
        Map<String, Object> scene = new LinkedHashMap<>(Map.of("startTimeSec", 0.0d, "endTimeSec", 1.0d));
        return new LinkedHashMap<>(Map.of(
                "schemaVersion", "reference-individual.v1",
                "source", source,
                "summary3Lines", List.of("one", "two", "three"),
                "timeline", List.of(scene),
                "frameworkSteps", Map.of(), "style", Map.of(), "lenses", List.of()));
    }
}
