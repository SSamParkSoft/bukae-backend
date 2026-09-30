package com.java.bukae.project.workflow;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.entity.*;
import com.java.bukae.project.repository.*;
import com.java.bukae.project.runtime.ProjectRuntimeInternalService;
import com.java.bukae.project.workflow.dto.ProjectWorkflowStartRequest;
import com.java.bukae.user.entity.plan.*;
import com.java.bukae.user.repository.plan.PlanOperationRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.plan.PlanAccessService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import java.time.LocalDateTime;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class ProjectWorkflowOutboxServiceTest {
    private final ProjectWorkflowOutboxRepository outboxes = mock(ProjectWorkflowOutboxRepository.class);
    private final ProjectRepository projects = mock(ProjectRepository.class);
    private final ProjectRuntimeInternalService runtime = mock(ProjectRuntimeInternalService.class);
    private final AccountLifecycleFence fence = mock(AccountLifecycleFence.class);
    private final PlanOperationRepository operations = mock(PlanOperationRepository.class);
    private final PlanAccessService access = mock(PlanAccessService.class);
    private final UUID projectId = UUID.randomUUID(), ownerId = UUID.randomUUID();
    private ProjectWorkflowOutboxService service;

    @BeforeEach void setup() {
        service = new ProjectWorkflowOutboxService(outboxes, projects, runtime, new TestTransactionManager(), fence, operations, access);
        ReflectionTestUtils.setField(service, "dispatchLeaseTimeoutSeconds", 120L);
    }

    @Test void enqueueRetiredBeforeReadsOrWrites() {
        assertThatThrownBy(() -> service.enqueue(new ProjectWorkflowStartRequest(projectId, ownerId, "old", null)))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.PROJECT_EXECUTION_RETIRED));
        verifyNoInteractions(outboxes, projects, runtime, fence, operations, access);
    }

    @Test void pendingAndStaleDispatchingAreDeadLetteredWithoutTemporal() {
        ProjectWorkflowOutbox pending = row(), stale = row();
        stale.markDispatching();
        when(outboxes.findTop20ByStatusInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(anyCollection(), any())).thenReturn(List.of(pending));
        when(outboxes.findTop20ByStatusAndUpdatedAtLessThanEqualOrderByUpdatedAtAsc(eq(ProjectWorkflowOutboxStatus.DISPATCHING), any())).thenReturn(List.of(stale));
        when(projects.findUserIdByProjectId(projectId)).thenReturn(Optional.of(ownerId));
        when(outboxes.findByIdForUpdate(pending.getOutboxId())).thenReturn(Optional.of(pending));
        when(outboxes.findByIdForUpdate(stale.getOutboxId())).thenReturn(Optional.of(stale));
        service.dispatchDueOutbox();
        assertThat(pending.getStatus()).isEqualTo(ProjectWorkflowOutboxStatus.DEAD_LETTERED);
        assertThat(stale.getStatus()).isEqualTo(ProjectWorkflowOutboxStatus.DEAD_LETTERED);
        verify(runtime, times(2)).retireProjectExecution(projectId);
    }

    @Test void dispatchedWorkWithActiveProjectOperationIsSettledAndIdempotent() {
        PlanOperation operation = PlanOperation.builder().operationId(UUID.randomUUID()).userId(ownerId)
                .resourceType(PlanResourceType.PROJECT).resourceId(projectId).status(PlanOperationStatus.IN_FLIGHT).build();
        when(projects.findUserIdByProjectId(projectId)).thenReturn(Optional.of(ownerId));
        when(operations.findTop20ByResourceTypeAndStatusOrderByAdmittedAtAsc(PlanResourceType.PROJECT, PlanOperationStatus.IN_FLIGHT))
                .thenAnswer(i -> operation.getStatus() == PlanOperationStatus.IN_FLIGHT ? List.of(operation) : List.of());
        when(operations.findByUserIdAndResourceTypeAndResourceIdAndStatus(ownerId, PlanResourceType.PROJECT, projectId, PlanOperationStatus.IN_FLIGHT)).thenReturn(List.of(operation));
        doAnswer(i -> { operation.fail(LocalDateTime.now()); return null; }).when(access).fail(ownerId, operation.getOperationId());
        service.dispatchDueOutbox();
        service.dispatchDueOutbox();
        assertThat(operation.getStatus()).isEqualTo(PlanOperationStatus.FAILED);
        verify(access).fail(ownerId, operation.getOperationId());
        verify(operations, never()).findTop20ByResourceTypeAndStatusOrderByAdmittedAtAsc(eq(PlanResourceType.REFERENCE_ANALYSIS), any());
        verify(operations, never()).findTop20ByResourceTypeAndStatusOrderByAdmittedAtAsc(eq(PlanResourceType.IDEATION), any());
    }

    private ProjectWorkflowOutbox row() {
        return ProjectWorkflowOutbox.pending(projectId, ProjectWorkflowOutboxSignalType.START_PROJECT, UUID.randomUUID().toString(), Map.of());
    }
    private static class TestTransactionManager extends AbstractPlatformTransactionManager {
        protected Object doGetTransaction() { return new Object(); }
        protected void doBegin(Object transaction, TransactionDefinition definition) { }
        protected void doCommit(DefaultTransactionStatus status) { }
        protected void doRollback(DefaultTransactionStatus status) { }
    }
}
