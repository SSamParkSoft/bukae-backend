package com.java.bukae.project.workflow;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.project.dto.internal.request.ProjectFailureRecordRequest;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectWorkflowOutbox;
import com.java.bukae.project.entity.ProjectWorkflowOutboxSignalType;
import com.java.bukae.project.entity.ProjectWorkflowOutboxStatus;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ProjectWorkflowOutboxRepository;
import com.java.bukae.project.runtime.ProjectRuntimeInternalService;
import com.java.bukae.project.workflow.dto.ProjectWorkflowApproveBriefSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowCreateGenerationSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowRequestBriefRevisionSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitBenchmarkSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitIntakeSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitPlanningMessageSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowStartRequest;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.lenient;

@ExtendWith(MockitoExtension.class)
class ProjectWorkflowOutboxServiceTest {

    @Mock
    private ProjectWorkflowOutboxRepository outboxRepository;

    @Mock
    private ProjectRepository projectRepository;

    @Mock
    private TemporalWorkflowGateway temporalWorkflowGateway;

    @Mock
    private ProjectRuntimeInternalService projectRuntimeInternalService;

    @Mock
    private AccountLifecycleFence lifecycleFence;

    private ProjectWorkflowOutboxService service;
    private TestTransactionManager transactionManager;

    @BeforeEach
    void setUp() {
        transactionManager = new TestTransactionManager();
        lenient().when(projectRepository.findUserIdByProjectId(any(UUID.class)))
                .thenReturn(Optional.of(UUID.randomUUID()));
        lenient().when(outboxRepository.findById(any(UUID.class)))
                .thenAnswer(invocation -> outboxRepository.findByIdForUpdate(invocation.getArgument(0)));
        service = new ProjectWorkflowOutboxService(
                outboxRepository,
                projectRepository,
                temporalWorkflowGateway,
                projectRuntimeInternalService,
                new ObjectMapper(),
                transactionManager,
                lifecycleFence
        );
        ReflectionTestUtils.setField(service, "enabled", true);
        ReflectionTestUtils.setField(service, "dispatchLeaseTimeoutSeconds", 120L);
        ReflectionTestUtils.setField(service, "maxAttempts", 1);
    }

    @Test
    void enqueue_shouldSuppressDuplicatePlanningMessageWhenOnlyAttemptIdDiffers() {
        List<ProjectWorkflowOutbox> savedOutboxes = stubOutboxDedupeStore();

        UUID projectId = UUID.randomUUID();
        UUID planningSessionId = UUID.randomUUID();
        UUID firstOutboxId = service.enqueue(new ProjectWorkflowSubmitPlanningMessageSignal(
                projectId,
                planningSessionId,
                UUID.randomUUID(),
                "free_text",
                "CTA를 더 직접적으로 바꿔줘",
                Map.of("message_type", "free_text")
        ));
        UUID secondOutboxId = service.enqueue(new ProjectWorkflowSubmitPlanningMessageSignal(
                projectId,
                planningSessionId,
                UUID.randomUUID(),
                "free_text",
                "CTA를 더 직접적으로 바꿔줘",
                Map.of("message_type", "free_text")
        ));

        assertThat(secondOutboxId).isEqualTo(firstOutboxId);
        assertThat(savedOutboxes).hasSize(1);
    }

    @Test
    void enqueue_shouldKeepRetryCommandSeparateFromInitialIntakeButSuppressDuplicateRetryAttemptIds() {
        List<ProjectWorkflowOutbox> savedOutboxes = stubOutboxDedupeStore();

        UUID projectId = UUID.randomUUID();
        UUID intakeSubmissionId = UUID.randomUUID();
        UUID initialOutboxId = service.enqueue(new ProjectWorkflowSubmitIntakeSignal(
                projectId,
                intakeSubmissionId,
                "PRODUCT_PROMOTION",
                Map.of(
                        "product_name", "에어슬림 무선 청소기",
                        "attemptId", UUID.randomUUID().toString()
                )
        ));
        UUID retryOutboxId = service.enqueue(new ProjectWorkflowSubmitIntakeSignal(
                projectId,
                intakeSubmissionId,
                "PRODUCT_PROMOTION",
                Map.of(
                        "product_name", "에어슬림 무선 청소기",
                        "attemptId", UUID.randomUUID().toString(),
                        "__retryAttemptId", UUID.randomUUID().toString(),
                        "__retryReason", "planning_retry"
                )
        ));
        UUID duplicateRetryOutboxId = service.enqueue(new ProjectWorkflowSubmitIntakeSignal(
                projectId,
                intakeSubmissionId,
                "PRODUCT_PROMOTION",
                Map.of(
                        "product_name", "에어슬림 무선 청소기",
                        "attemptId", UUID.randomUUID().toString(),
                        "__retryAttemptId", UUID.randomUUID().toString(),
                        "__retryReason", "planning_retry"
                )
        ));

        assertThat(retryOutboxId).isNotEqualTo(initialOutboxId);
        assertThat(duplicateRetryOutboxId).isEqualTo(retryOutboxId);
        assertThat(savedOutboxes).hasSize(2);
    }

    @Test
    void enqueue_shouldSuppressDuplicatePlanningRefreshWhenOnlyAttemptIdDiffers() {
        List<ProjectWorkflowOutbox> savedOutboxes = stubOutboxDedupeStore();

        UUID projectId = UUID.randomUUID();
        UUID planningSessionId = UUID.randomUUID();
        UUID firstOutboxId = service.enqueue(new ProjectWorkflowSubmitPlanningMessageSignal(
                projectId,
                planningSessionId,
                UUID.randomUUID(),
                "refresh_request",
                "refresh_mode=more_options",
                Map.of("message_type", "refresh_request", "refresh_mode", "more_options")
        ));
        UUID secondOutboxId = service.enqueue(new ProjectWorkflowSubmitPlanningMessageSignal(
                projectId,
                planningSessionId,
                UUID.randomUUID(),
                "refresh_request",
                "refresh_mode=more_options",
                Map.of("message_type", "refresh_request", "refresh_mode", "more_options")
        ));

        assertThat(secondOutboxId).isEqualTo(firstOutboxId);
        assertThat(savedOutboxes).hasSize(1);
    }

    @Test
    void enqueue_shouldSuppressDuplicateApproveBriefForSameBriefVersion() {
        List<ProjectWorkflowOutbox> savedOutboxes = stubOutboxDedupeStore();

        UUID projectId = UUID.randomUUID();
        UUID briefVersionId = UUID.randomUUID();
        UUID firstOutboxId = service.enqueue(new ProjectWorkflowApproveBriefSignal(
                projectId,
                briefVersionId,
                UUID.randomUUID()
        ));
        UUID secondOutboxId = service.enqueue(new ProjectWorkflowApproveBriefSignal(
                projectId,
                briefVersionId,
                UUID.randomUUID()
        ));

        assertThat(secondOutboxId).isEqualTo(firstOutboxId);
        assertThat(savedOutboxes).hasSize(1);
    }

    @Test
    void enqueue_shouldSuppressDuplicateBriefRevisionWhenOnlyAttemptIdDiffers() {
        List<ProjectWorkflowOutbox> savedOutboxes = stubOutboxDedupeStore();

        UUID projectId = UUID.randomUUID();
        UUID planningSessionId = UUID.randomUUID();
        UUID briefVersionId = UUID.randomUUID();
        UUID firstOutboxId = service.enqueue(new ProjectWorkflowRequestBriefRevisionSignal(
                projectId,
                planningSessionId,
                UUID.randomUUID(),
                briefVersionId,
                "CTA를 더 직접적으로 바꿔줘"
        ));
        UUID secondOutboxId = service.enqueue(new ProjectWorkflowRequestBriefRevisionSignal(
                projectId,
                planningSessionId,
                UUID.randomUUID(),
                briefVersionId,
                "CTA를 더 직접적으로 바꿔줘"
        ));

        assertThat(secondOutboxId).isEqualTo(firstOutboxId);
        assertThat(savedOutboxes).hasSize(1);
    }

    @Test
    void enqueue_shouldSuppressDuplicateGenerationSignalForSameGenerationRequest() {
        List<ProjectWorkflowOutbox> savedOutboxes = stubOutboxDedupeStore();

        UUID projectId = UUID.randomUUID();
        UUID generationRequestId = UUID.randomUUID();
        UUID briefVersionId = UUID.randomUUID();
        UUID firstOutboxId = service.enqueue(new ProjectWorkflowCreateGenerationSignal(
                projectId,
                generationRequestId,
                briefVersionId,
                "single",
                1
        ));
        UUID secondOutboxId = service.enqueue(new ProjectWorkflowCreateGenerationSignal(
                projectId,
                generationRequestId,
                briefVersionId,
                "single",
                1
        ));

        assertThat(secondOutboxId).isEqualTo(firstOutboxId);
        assertThat(savedOutboxes).hasSize(1);
    }

    @Test
    void enqueue_shouldDeduplicateDirectBenchmarkSignalByIdempotencyHashAndPreserveVersionMetadata() {
        List<ProjectWorkflowOutbox> savedOutboxes = stubOutboxDedupeStore();

        UUID projectId = UUID.randomUUID();
        UUID generationRequestId = UUID.randomUUID();
        UUID briefVersionId = UUID.randomUUID();
        UUID benchmarkAnalysisId = UUID.randomUUID();
        ProjectWorkflowCreateGenerationSignal signal = new ProjectWorkflowCreateGenerationSignal(
                projectId,
                generationRequestId,
                briefVersionId,
                "DIRECT_BENCHMARK_V1",
                1,
                "standard",
                benchmarkAnalysisId,
                null,
                Map.of("directIdempotencyKey", "direct-key", "directRequestHash", "hash"),
                "direct-benchmark-generation.v1",
                "BENCHMARK",
                "SHOOTING_GUIDE_SCRIPT_V1"
        );

        UUID firstOutboxId = service.enqueue(signal, "direct-key:hash");
        UUID secondOutboxId = service.enqueue(signal, "direct-key:hash");

        assertThat(secondOutboxId).isEqualTo(firstOutboxId);
        assertThat(savedOutboxes).hasSize(1);
        assertThat(savedOutboxes.getFirst().getPayload())
                .containsEntry("payloadVersion", "direct-benchmark-generation.v1")
                .containsEntry("sourceType", "BENCHMARK")
                .containsEntry("outputProfile", "SHOOTING_GUIDE_SCRIPT_V1");
    }

    @Test
    void dispatchDueOutbox_shouldRecoverStaleDispatchingRows() {
        ProjectWorkflowOutbox stale = pendingOutbox();
        stale.markDispatching();
        ReflectionTestUtils.setField(stale, "updatedAt", LocalDateTime.now().minusMinutes(5));

        when(outboxRepository.findTop20ByStatusAndUpdatedAtLessThanEqualOrderByUpdatedAtAsc(
                any(ProjectWorkflowOutboxStatus.class), any(LocalDateTime.class)))
                .thenReturn(List.of(stale));
        when(outboxRepository.findByIdForUpdate(stale.getOutboxId())).thenReturn(Optional.of(stale));
        when(outboxRepository.findTop20ByStatusInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
                anyCollection(), any(LocalDateTime.class)))
                .thenReturn(List.of());

        service.dispatchDueOutbox();

        assertThat(stale.getStatus()).isEqualTo(ProjectWorkflowOutboxStatus.FAILED);
        assertThat(stale.getLastError()).isEqualTo("dispatch lease expired");
        verify(outboxRepository).save(stale);
    }

    @Test
    void dispatchDueOutbox_shouldDeadLetterAfterMaxAttempts() {
        ProjectWorkflowOutbox outbox = pendingOutbox();

        when(outboxRepository.findTop20ByStatusAndUpdatedAtLessThanEqualOrderByUpdatedAtAsc(
                any(ProjectWorkflowOutboxStatus.class), any(LocalDateTime.class)))
                .thenReturn(List.of());
        when(outboxRepository.findTop20ByStatusInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
                anyCollection(), any(LocalDateTime.class)))
                .thenReturn(List.of(outbox));
        when(outboxRepository.findByIdForUpdate(outbox.getOutboxId())).thenReturn(Optional.of(outbox));
        when(outboxRepository.findById(outbox.getOutboxId())).thenReturn(Optional.of(outbox));
        org.mockito.Mockito.doThrow(new RuntimeException("temporal down"))
                .when(temporalWorkflowGateway)
                .submitBenchmark(any(ProjectWorkflowSubmitBenchmarkSignal.class));

        service.dispatchDueOutbox();

        assertThat(outbox.getStatus()).isEqualTo(ProjectWorkflowOutboxStatus.DEAD_LETTERED);
        assertThat(outbox.getLastError()).contains("temporal down");
        verify(outboxRepository, times(2)).save(outbox);
        verify(projectRuntimeInternalService).recordProjectFailure(any(), any());
    }

    @Test
    void dispatchDueOutbox_shouldKeepDeadLetteredWhenFailureSurfacingThrows() {
        ProjectWorkflowOutbox outbox = pendingOutbox();

        when(outboxRepository.findTop20ByStatusAndUpdatedAtLessThanEqualOrderByUpdatedAtAsc(
                any(ProjectWorkflowOutboxStatus.class), any(LocalDateTime.class)))
                .thenReturn(List.of());
        when(outboxRepository.findTop20ByStatusInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
                anyCollection(), any(LocalDateTime.class)))
                .thenReturn(List.of(outbox));
        when(outboxRepository.findByIdForUpdate(outbox.getOutboxId())).thenReturn(Optional.of(outbox));
        when(outboxRepository.findById(outbox.getOutboxId())).thenReturn(Optional.of(outbox));
        doThrow(new RuntimeException("temporal down"))
                .when(temporalWorkflowGateway)
                .submitBenchmark(any(ProjectWorkflowSubmitBenchmarkSignal.class));
        doThrow(new RuntimeException("failure surfacing down"))
                .when(projectRuntimeInternalService)
                .recordProjectFailure(any(), any(ProjectFailureRecordRequest.class));

        service.dispatchDueOutbox();

        assertThat(outbox.getStatus()).isEqualTo(ProjectWorkflowOutboxStatus.DEAD_LETTERED);
        assertThat(outbox.getLastError()).contains("temporal down");
        verify(outboxRepository, times(2)).save(outbox);
    }

    @Test
    void dispatchDueOutbox_shouldNotRecordApproveBriefDeadLetterWithoutFence() {
        UUID projectId = UUID.randomUUID();
        ProjectWorkflowOutbox outbox = ProjectWorkflowOutbox.pending(
                projectId,
                ProjectWorkflowOutboxSignalType.APPROVE_BRIEF,
                "approve-" + UUID.randomUUID(),
                Map.of(
                        "projectId", projectId,
                        "briefVersionId", UUID.randomUUID(),
                        "approvedByUserId", UUID.randomUUID()
                )
        );

        when(outboxRepository.findTop20ByStatusAndUpdatedAtLessThanEqualOrderByUpdatedAtAsc(
                any(ProjectWorkflowOutboxStatus.class), any(LocalDateTime.class)))
                .thenReturn(List.of());
        when(outboxRepository.findTop20ByStatusInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
                anyCollection(), any(LocalDateTime.class)))
                .thenReturn(List.of(outbox));
        when(outboxRepository.findByIdForUpdate(outbox.getOutboxId())).thenReturn(Optional.of(outbox));
        when(outboxRepository.findById(outbox.getOutboxId())).thenReturn(Optional.of(outbox));
        doThrow(new RuntimeException("temporal down"))
                .when(temporalWorkflowGateway)
                .approveBrief(any(ProjectWorkflowApproveBriefSignal.class));

        service.dispatchDueOutbox();

        assertThat(outbox.getStatus()).isEqualTo(ProjectWorkflowOutboxStatus.DEAD_LETTERED);
        assertThat(outbox.getLastError()).contains("temporal down");
        verify(projectRuntimeInternalService, never())
                .recordProjectFailure(any(), any(ProjectFailureRecordRequest.class));
    }

    @Test
    void dispatchDueOutbox_shouldPropagatePlanningSessionIdForPlanningMessageDeadLetter() {
        UUID projectId = UUID.randomUUID();
        UUID planningSessionId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        ProjectWorkflowOutbox outbox = ProjectWorkflowOutbox.pending(
                projectId,
                ProjectWorkflowOutboxSignalType.SUBMIT_PLANNING_MESSAGE,
                "planning-message-" + UUID.randomUUID(),
                Map.of(
                        "projectId", projectId,
                        "planningSessionId", planningSessionId,
                        "messageType", "free_text",
                        "message", "다시 정리해줘",
                        "payload", Map.of("attemptId", attemptId)
                )
        );

        when(outboxRepository.findTop20ByStatusAndUpdatedAtLessThanEqualOrderByUpdatedAtAsc(
                any(ProjectWorkflowOutboxStatus.class), any(LocalDateTime.class)))
                .thenReturn(List.of());
        when(outboxRepository.findTop20ByStatusInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
                anyCollection(), any(LocalDateTime.class)))
                .thenReturn(List.of(outbox));
        when(outboxRepository.findByIdForUpdate(outbox.getOutboxId())).thenReturn(Optional.of(outbox));
        when(outboxRepository.findById(outbox.getOutboxId())).thenReturn(Optional.of(outbox));
        doThrow(new RuntimeException("temporal down"))
                .when(temporalWorkflowGateway)
                .submitPlanningMessage(any(ProjectWorkflowSubmitPlanningMessageSignal.class));

        service.dispatchDueOutbox();

        ArgumentCaptor<ProjectFailureRecordRequest> failureCaptor =
                ArgumentCaptor.forClass(ProjectFailureRecordRequest.class);
        verify(projectRuntimeInternalService).recordProjectFailure(any(), failureCaptor.capture());
        assertThat(failureCaptor.getValue().source()).isEqualTo("planning");
        assertThat(failureCaptor.getValue().planningSessionId()).isEqualTo(planningSessionId);
        assertThat(failureCaptor.getValue().attemptId()).isEqualTo(attemptId);
    }

    @Test
    void dispatchDueOutbox_shouldSkipFreshDispatchingRows() {
        ProjectWorkflowOutbox fresh = pendingOutbox();
        fresh.markDispatching();

        when(outboxRepository.findTop20ByStatusAndUpdatedAtLessThanEqualOrderByUpdatedAtAsc(
                any(ProjectWorkflowOutboxStatus.class), any(LocalDateTime.class)))
                .thenReturn(List.of());
        when(outboxRepository.findTop20ByStatusInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
                anyCollection(), any(LocalDateTime.class)))
                .thenReturn(List.of());

        service.dispatchDueOutbox();

        assertThat(fresh.getStatus()).isEqualTo(ProjectWorkflowOutboxStatus.DISPATCHING);
        verify(temporalWorkflowGateway, never()).submitBenchmark(any());
    }

    @Test
    void dispatchDueOutbox_shouldNotDispatchDispatchingRowEvenIfSelected() {
        ProjectWorkflowOutbox dispatching = pendingOutbox();
        dispatching.markDispatching();

        when(outboxRepository.findTop20ByStatusAndUpdatedAtLessThanEqualOrderByUpdatedAtAsc(
                any(ProjectWorkflowOutboxStatus.class), any(LocalDateTime.class)))
                .thenReturn(List.of());
        when(outboxRepository.findTop20ByStatusInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
                anyCollection(), any(LocalDateTime.class)))
                .thenReturn(List.of(dispatching));
        when(outboxRepository.findByIdForUpdate(dispatching.getOutboxId())).thenReturn(Optional.of(dispatching));

        service.dispatchDueOutbox();

        assertThat(dispatching.getStatus()).isEqualTo(ProjectWorkflowOutboxStatus.DISPATCHING);
        verify(temporalWorkflowGateway, never()).submitBenchmark(any());
    }

    @Test
    void dispatchDueOutbox_shouldUseRequiresNewForLockingOutboxRows() {
        ProjectWorkflowOutbox dispatching = pendingOutbox();
        dispatching.markDispatching();

        when(outboxRepository.findTop20ByStatusAndUpdatedAtLessThanEqualOrderByUpdatedAtAsc(
                any(ProjectWorkflowOutboxStatus.class), any(LocalDateTime.class)))
                .thenReturn(List.of());
        when(outboxRepository.findTop20ByStatusInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
                anyCollection(), any(LocalDateTime.class)))
                .thenReturn(List.of(dispatching));
        when(outboxRepository.findByIdForUpdate(dispatching.getOutboxId())).thenReturn(Optional.of(dispatching));

        service.dispatchDueOutbox();

        assertThat(transactionManager.propagationBehaviors())
                .contains(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Test
    void dispatchDueOutbox_shouldDeadLetterStartProjectWhenProjectIsCancelled() {
        UUID projectId = UUID.randomUUID();
        Project project = Project.create(UUID.randomUUID(), "취소된 프로젝트");
        project.markCancelled("사용자 취소");
        ReflectionTestUtils.setField(project, "projectId", projectId);
        ProjectWorkflowOutbox outbox = pendingStartOutbox(projectId);

        when(outboxRepository.findTop20ByStatusAndUpdatedAtLessThanEqualOrderByUpdatedAtAsc(
                any(ProjectWorkflowOutboxStatus.class), any(LocalDateTime.class)))
                .thenReturn(List.of());
        when(outboxRepository.findTop20ByStatusInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
                anyCollection(), any(LocalDateTime.class)))
                .thenReturn(List.of(outbox));
        when(outboxRepository.findByIdForUpdate(outbox.getOutboxId())).thenReturn(Optional.of(outbox));
        when(projectRepository.findById(projectId)).thenReturn(Optional.of(project));
        when(outboxRepository.findById(outbox.getOutboxId())).thenReturn(Optional.of(outbox));

        service.dispatchDueOutbox();

        assertThat(outbox.getStatus()).isEqualTo(ProjectWorkflowOutboxStatus.DEAD_LETTERED);
        assertThat(outbox.getLastError()).contains("CANCELLED");
        verify(temporalWorkflowGateway, never()).startProjectWorkflow(any(ProjectWorkflowStartRequest.class));
    }

    @Test
    void dispatchDueOutbox_shouldPreserveExistingRunIdWhenAlreadyStartedRetryReturnsNullRunId() {
        UUID projectId = UUID.randomUUID();
        Project project = Project.create(UUID.randomUUID(), "이미 시작된 프로젝트");
        ReflectionTestUtils.setField(project, "projectId", projectId);
        project.updateWorkflowBinding("project-" + projectId, "run-existing");
        ProjectWorkflowOutbox outbox = pendingStartOutbox(projectId);

        when(outboxRepository.findTop20ByStatusAndUpdatedAtLessThanEqualOrderByUpdatedAtAsc(
                any(ProjectWorkflowOutboxStatus.class), any(LocalDateTime.class)))
                .thenReturn(List.of());
        when(outboxRepository.findTop20ByStatusInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
                anyCollection(), any(LocalDateTime.class)))
                .thenReturn(List.of(outbox));
        when(outboxRepository.findByIdForUpdate(outbox.getOutboxId())).thenReturn(Optional.of(outbox));
        when(projectRepository.findById(projectId)).thenReturn(Optional.of(project), Optional.of(project));
        when(temporalWorkflowGateway.startProjectWorkflow(any(ProjectWorkflowStartRequest.class)))
                .thenReturn(ProjectWorkflowStartResult.started("project-" + projectId, null));
        when(outboxRepository.findById(outbox.getOutboxId())).thenReturn(Optional.of(outbox));

        service.dispatchDueOutbox();

        assertThat(project.getActiveWorkflowId()).isEqualTo("project-" + projectId);
        assertThat(project.getActiveRunId()).isEqualTo("run-existing");
        assertThat(outbox.getStatus()).isEqualTo(ProjectWorkflowOutboxStatus.DISPATCHED);
    }

    private List<ProjectWorkflowOutbox> stubOutboxDedupeStore() {
        ReflectionTestUtils.setField(service, "enabled", false);
        List<ProjectWorkflowOutbox> savedOutboxes = new ArrayList<>();
        when(outboxRepository.findByDedupeKey(anyString())).thenAnswer(invocation -> {
            String dedupeKey = invocation.getArgument(0);
            return savedOutboxes.stream()
                    .filter(outbox -> outbox.getDedupeKey().equals(dedupeKey))
                    .findFirst();
        });
        when(outboxRepository.save(any(ProjectWorkflowOutbox.class))).thenAnswer(invocation -> {
            ProjectWorkflowOutbox outbox = invocation.getArgument(0);
            savedOutboxes.add(outbox);
            return outbox;
        });
        return savedOutboxes;
    }

    private ProjectWorkflowOutbox pendingOutbox() {
        UUID projectId = UUID.randomUUID();
        return ProjectWorkflowOutbox.pending(
                projectId,
                ProjectWorkflowOutboxSignalType.SUBMIT_BENCHMARK,
                "dedupe-" + UUID.randomUUID(),
                Map.of(
                        "projectId", projectId,
                        "benchmarkSubmissionId", UUID.randomUUID(),
                        "sourceUrl", "https://example.com/video",
                        "normalizedSourceUrl", "https://example.com/video",
                        "platformType", "YOUTUBE"
                )
        );
    }

    private ProjectWorkflowOutbox pendingStartOutbox(UUID projectId) {
        return ProjectWorkflowOutbox.pending(
                projectId,
                ProjectWorkflowOutboxSignalType.START_PROJECT,
                "start-" + projectId,
                Map.of(
                        "projectId", projectId,
                        "userId", UUID.randomUUID(),
                        "title", "새 프로젝트",
                        "memo", "memo"
                )
        );
    }

    private static class TestTransactionManager extends AbstractPlatformTransactionManager {
        private final List<Integer> propagationBehaviors = new ArrayList<>();

        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
            propagationBehaviors.add(definition.getPropagationBehavior());
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
        }

        private List<Integer> propagationBehaviors() {
            return propagationBehaviors;
        }
    }
}
