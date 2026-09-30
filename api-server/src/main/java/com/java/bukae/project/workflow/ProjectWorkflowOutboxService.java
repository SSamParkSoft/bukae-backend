package com.java.bukae.project.workflow;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.entity.ProjectWorkflowOutboxStatus;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ProjectWorkflowOutboxRepository;
import com.java.bukae.project.runtime.ProjectRuntimeInternalService;
import com.java.bukae.project.workflow.dto.ProjectWorkflowStartRequest;
import com.java.bukae.project.workflow.dto.ProjectWorkflowPrepareReferenceTemplateSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowCreateGenerationSignal;
import com.java.bukae.user.entity.plan.PlanResourceType;
import com.java.bukae.user.entity.plan.PlanOperationStatus;
import com.java.bukae.user.repository.plan.PlanOperationRepository;
import com.java.bukae.user.service.plan.PlanAccessService;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** Legacy outbox is retained for stored rows and terminal cleanup, never for dispatch. */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProjectWorkflowOutboxService {
    private final ProjectWorkflowOutboxRepository outboxRepository;
    private final ProjectRepository projectRepository;
    private final ProjectRuntimeInternalService projectRuntimeInternalService;
    private final PlatformTransactionManager transactionManager;
    private final AccountLifecycleFence lifecycleFence;
    private final PlanOperationRepository planOperationRepository;
    private final PlanAccessService planAccessService;

    @Value("${app.temporal.outbox.dispatch-lease-timeout-seconds:120}")
    private long dispatchLeaseTimeoutSeconds;

    public UUID enqueue(ProjectWorkflowStartRequest request) { throw retired(); }
    public UUID enqueue(ProjectWorkflowPrepareReferenceTemplateSignal signal) { throw retired(); }
    public UUID enqueue(ProjectWorkflowCreateGenerationSignal signal) { throw retired(); }
    public UUID enqueue(ProjectWorkflowCreateGenerationSignal signal, String idempotencyKey) { throw retired(); }
    public UUID enqueue(ProjectWorkflowCommandEnvelope envelope) { throw retired(); }

    @Scheduled(fixedDelayString = "${app.temporal.outbox.dispatch-interval-ms:5000}")
    public void dispatchDueOutbox() {
        // Cleanup must work with Temporal disabled and with already-dispatched old workflows.
        for (var operation : planOperationRepository.findTop20ByResourceTypeAndStatusOrderByAdmittedAtAsc(
                PlanResourceType.PROJECT, PlanOperationStatus.IN_FLIGHT)) {
            retireSafely(operation.getResourceId());
        }
        for (var item : outboxRepository.findTop20ByStatusInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
                List.of(ProjectWorkflowOutboxStatus.PENDING, ProjectWorkflowOutboxStatus.FAILED), LocalDateTime.now())) {
            retireOutbox(item.getOutboxId(), item.getProjectId());
        }
        for (var item : outboxRepository.findTop20ByStatusAndUpdatedAtLessThanEqualOrderByUpdatedAtAsc(
                ProjectWorkflowOutboxStatus.DISPATCHING, LocalDateTime.now().minusSeconds(dispatchLeaseTimeoutSeconds))) {
            retireOutbox(item.getOutboxId(), item.getProjectId());
        }
    }

    private void retireSafely(UUID projectId) {
        try {
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> retireOwnedProject(projectId));
        } catch (RuntimeException failure) {
            log.warn("Legacy project terminal cleanup failed: project_id={}", projectId, failure);
        }
    }

    private void retireOwnedProject(UUID projectId) {
        UUID ownerId = projectRepository.findUserIdByProjectId(projectId).orElse(null);
        if (ownerId == null) return;
        lifecycleFence.lockActive(ownerId);
        projectRuntimeInternalService.retireProjectExecution(projectId);
        // Use existing failure settlement. REFERENCE_ANALYSIS and IDEATION are excluded.
        for (var operation : planOperationRepository.findByUserIdAndResourceTypeAndResourceIdAndStatus(
                ownerId, PlanResourceType.PROJECT, projectId, PlanOperationStatus.IN_FLIGHT)) {
            planAccessService.fail(ownerId, operation.getOperationId());
        }
    }

    private void retireOutbox(UUID outboxId, UUID projectId) {
        try {
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                UUID ownerId = projectRepository.findUserIdByProjectId(projectId).orElse(null);
                if (ownerId != null) {
                    lifecycleFence.lockActive(ownerId);
                    retireOwnedProject(projectId);
                }
                outboxRepository.findByIdForUpdate(outboxId)
                        .filter(item -> item.getStatus() != ProjectWorkflowOutboxStatus.DISPATCHED
                                && item.getStatus() != ProjectWorkflowOutboxStatus.DEAD_LETTERED)
                        .ifPresent(item -> {
                            item.markDeadLettered("PROJECT_EXECUTION_RETIRED");
                            outboxRepository.save(item);
                        });
            });
        } catch (RuntimeException failure) {
            log.warn("Legacy outbox terminal cleanup failed: outbox_id={}", outboxId, failure);
        }
    }

    private BusinessException retired() { return new BusinessException(ErrorCode.PROJECT_EXECUTION_RETIRED); }
}
