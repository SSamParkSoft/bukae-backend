package com.java.bukae.project.integration;

import com.java.bukae.project.ReferenceAnalysisV2Fixture;
import com.java.bukae.project.entity.GenerationStatus;
import com.java.bukae.project.entity.ProjectWorkflowOutboxSignalType;
import com.java.bukae.project.entity.ProjectWorkflowOutboxStatus;
import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.entity.ReferenceGuideGenerationOperationStatus;
import com.java.bukae.project.repository.GenerationRequestRepository;
import com.java.bukae.project.repository.ProjectWorkflowOutboxRepository;
import com.java.bukae.project.repository.ReferenceAnalysisRepository;
import com.java.bukae.project.repository.ReferenceGuideGenerationOperationRepository;
import com.java.bukae.project.service.ReferenceGuideGenerationService;
import com.java.bukae.project.workflow.ProjectWorkflowStartResult;
import com.java.bukae.project.workflow.TemporalWorkflowGateway;
import com.java.bukae.project.workflow.dto.ProjectWorkflowStartRequest;
import com.java.bukae.project.dto.request.ReferenceGuideGenerationRequest;
import com.java.bukae.user.entity.credit.CreditEvent;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.credit.CreditService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "app.temporal.outbox.enabled=true",
        "spring.task.scheduling.enabled=false"
})
class ReferenceGuideGenerationAfterCommitDispatchIntegrationTest {

    @Autowired
    private ReferenceGuideGenerationService referenceGuideGenerationService;

    @Autowired
    private ReferenceAnalysisRepository referenceAnalysisRepository;

    @Autowired
    private ReferenceGuideGenerationOperationRepository operationRepository;

    @Autowired
    private GenerationRequestRepository generationRequestRepository;

    @Autowired
    private ProjectWorkflowOutboxRepository outboxRepository;

    @MockitoBean
    private TemporalWorkflowGateway temporalWorkflowGateway;

    @MockitoBean
    private AccountLifecycleFence accountLifecycleFence;

    @MockitoBean
    private CreditService creditService;

    @Test
    @DisplayName("Reference guide workflow start afterCommit은 새 transaction에서 generation을 enqueue해야 한다")
    void guideGenerationWorkflowStart_afterCommitCreatesGenerationRequestAndOutboxInFreshTransaction() {
        UUID userId = UUID.randomUUID();
        ReferenceAnalysis referenceAnalysis = ReferenceAnalysis.create(
                userId,
                UUID.randomUUID(),
                "https://www.youtube.com/shorts/reference-guide",
                "YOUTUBE",
                "reference-guide",
                "reference guide",
                null,
                "reference-guide-" + UUID.randomUUID(),
                Set.of());
        referenceAnalysis.authorizeMetadata(60.0d, List.of());
        referenceAnalysis.markPersisting();
        referenceAnalysis.complete(ReferenceAnalysisV2Fixture.result());
        referenceAnalysisRepository.saveAndFlush(referenceAnalysis);
        UUID referenceAnalysisId = referenceAnalysis.getReferenceAnalysisId();

        CreditEvent creditEvent = org.mockito.Mockito.mock(CreditEvent.class);
        given(creditEvent.getEventId()).willReturn(UUID.randomUUID());
        given(creditService.deductCredit(any(), any(), any(), any())).willReturn(creditEvent);
        given(temporalWorkflowGateway.startProjectWorkflow(any()))
                .willAnswer(invocation -> {
                    ProjectWorkflowStartRequest request = invocation.getArgument(0);
                    return ProjectWorkflowStartResult.started(
                            "project-" + request.projectId(), "run-after-commit");
                });

        var response = referenceGuideGenerationService.begin(
                userId,
                referenceAnalysisId,
                new ReferenceGuideGenerationRequest(ReferenceGuideGenerationService.OUTPUT_PROFILE),
                "guide-after-commit-key");

        assertThatCode(() -> {
            TestTransaction.flagForCommit();
            TestTransaction.end();
        }).doesNotThrowAnyException();

        var operation = operationRepository.findByProjectId(response.projectId()).orElseThrow();
        assertThat(operation.getStatus()).isEqualTo(ReferenceGuideGenerationOperationStatus.GENERATION_ENQUEUED);
        assertThat(operation.getWorkflowRunId()).isEqualTo("run-after-commit");

        var generationRequest = generationRequestRepository
                .findById(operation.getGenerationRequestId()).orElseThrow();
        assertThat(generationRequest.getStatus()).isEqualTo(GenerationStatus.PREPARING);
        assertThat(generationRequest.getReferenceAnalysisId()).isEqualTo(referenceAnalysisId);

        assertThat(outboxRepository.findAll())
                .filteredOn(outbox -> outbox.getSignalType() == ProjectWorkflowOutboxSignalType.REQUEST_GENERATION)
                .singleElement()
                .extracting("status")
                .isEqualTo(ProjectWorkflowOutboxStatus.DISPATCHED);
        verify(creditService, times(1)).deductCredit(any(), any(), any(), any());
        verify(temporalWorkflowGateway, times(1)).startProjectWorkflow(any());
        verify(temporalWorkflowGateway, times(1)).requestGeneration(any());
    }
}
