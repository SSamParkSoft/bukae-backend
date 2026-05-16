package com.java.bukae.project.workflow;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectWorkflowOutbox;
import com.java.bukae.project.entity.ProjectWorkflowOutboxSignalType;
import com.java.bukae.project.entity.ProjectWorkflowOutboxStatus;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ProjectWorkflowOutboxRepository;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitBenchmarkSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowStartRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProjectWorkflowOutboxServiceTest {

    @Mock
    private ProjectWorkflowOutboxRepository outboxRepository;

    @Mock
    private ProjectRepository projectRepository;

    @Mock
    private TemporalWorkflowGateway temporalWorkflowGateway;

    private ProjectWorkflowOutboxService service;
    private TestTransactionManager transactionManager;

    @BeforeEach
    void setUp() {
        transactionManager = new TestTransactionManager();
        service = new ProjectWorkflowOutboxService(
                outboxRepository,
                projectRepository,
                temporalWorkflowGateway,
                new ObjectMapper(),
                transactionManager
        );
        ReflectionTestUtils.setField(service, "enabled", true);
        ReflectionTestUtils.setField(service, "dispatchLeaseTimeoutSeconds", 120L);
        ReflectionTestUtils.setField(service, "maxAttempts", 1);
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
