package com.java.bukae.project.workflow.cleanup;

import com.java.bukae.project.entity.GenerationRequest;
import com.java.bukae.project.entity.GenerationStatus;
import com.java.bukae.project.entity.ProjectWorkflowOutbox;
import com.java.bukae.project.entity.ProjectWorkflowOutboxStatus;
import com.java.bukae.project.entity.ProjectWorkflowOutboxSignalType;
import com.java.bukae.project.entity.ReferenceGuideGenerationOperation;
import com.java.bukae.project.entity.ReferenceGuideGenerationOperationStatus;
import com.java.bukae.project.repository.GenerationRequestRepository;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ProjectWorkflowOutboxRepository;
import com.java.bukae.project.repository.ReferenceAnalysisRepository;
import com.java.bukae.project.repository.ReferenceGuideGenerationOperationRepository;
import com.java.bukae.user.entity.credit.CreditEvent;
import com.java.bukae.user.entity.credit.CreditEventStatus;
import com.java.bukae.user.entity.credit.CreditEventType;
import com.java.bukae.user.repository.credit.CreditEventRepository;
import com.java.bukae.user.service.credit.CreditReservationService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** Default-disabled, single-use, exact-manifest stale-work cleanup. */
@Service
@RequiredArgsConstructor
public class StaleWorkflowCleanupService {
    private static final int APPROVED_TARGET_COUNT = 3;
    private static final String REASON = "approved stale workflow cleanup";

    private final ReferenceGuideGenerationOperationRepository operations;
    private final ProjectRepository projects;
    private final ReferenceAnalysisRepository analyses;
    private final GenerationRequestRepository generations;
    private final ProjectWorkflowOutboxRepository outboxes;
    private final CreditEventRepository credits;
    private final CreditReservationService creditReservations;

    @Transactional
    public void execute(StaleWorkflowCleanupManifest manifest) {
        List<StaleWorkflowCleanupManifest.Target> targets = requireExactTargets(manifest);
        // Stable ordering prevents cross-target lock inversion.
        for (StaleWorkflowCleanupManifest.Target target : targets.stream()
                .sorted(Comparator.comparing(StaleWorkflowCleanupManifest.Target::operationId)).toList()) {
            cleanTarget(target);
        }
    }

    private List<StaleWorkflowCleanupManifest.Target> requireExactTargets(StaleWorkflowCleanupManifest manifest) {
        if (manifest == null || manifest.targets() == null || manifest.workflows() == null
                || manifest.targets().size() != APPROVED_TARGET_COUNT || manifest.workflows().size() != APPROVED_TARGET_COUNT
                || manifest.targets().stream().map(StaleWorkflowCleanupManifest.Target::operationId).distinct().count()
                != APPROVED_TARGET_COUNT || manifest.workflows().stream()
                .anyMatch(workflow -> workflow.workflowId() == null || workflow.runId() == null
                        || !"ProjectWorkflow".equals(workflow.workflowType())
                        || !"project-lifecycle".equals(workflow.taskQueue()))
                || manifest.workflows().stream().map(StaleWorkflowCleanupManifest.WorkflowTarget::runId).distinct().count()
                != APPROVED_TARGET_COUNT) {
            throw new IllegalStateException("exact three-target cleanup manifest is required");
        }
        return manifest.targets();
    }

    private void cleanTarget(StaleWorkflowCleanupManifest.Target target) {
        ReferenceGuideGenerationOperation operation = operations.findForUpdate(target.operationId())
                .orElseThrow(() -> new IllegalStateException("manifest operation is missing"));
        assertOperation(operation, target);
        projects.findByProjectIdAndUserIdForUpdate(target.projectId(), target.userId())
                .orElseThrow(() -> new IllegalStateException("manifest project ownership mismatch"));
        analyses.findByReferenceAnalysisIdAndUserIdForUpdate(target.referenceAnalysisId(), target.userId())
                .orElseThrow(() -> new IllegalStateException("manifest reference ownership mismatch"));

        deadLetterDispatchable(target.startOutboxId(), target.projectId(), ProjectWorkflowOutboxSignalType.START_PROJECT);
        if (target.expectedStatus() == ReferenceGuideGenerationOperationStatus.GENERATION_ENQUEUED) {
            deadLetterDispatchable(target.requestGenerationOutboxId(), target.projectId(),
                    ProjectWorkflowOutboxSignalType.REQUEST_GENERATION);
            GenerationRequest generation = generations.findForUpdateByGenerationRequestIdAndProjectId(
                            target.generationRequestId(), target.projectId())
                    .orElseThrow(() -> new IllegalStateException("manifest generation is missing"));
            if (!target.referenceAnalysisId().equals(generation.getReferenceAnalysisId())
                    || generation.getStatus() == GenerationStatus.COMPLETED
                    || generation.getStatus() == GenerationStatus.FAILED
                    || generation.getStatus() == GenerationStatus.CANCELLED) {
                throw new IllegalStateException("generation correlation/status mismatch");
            }
            generation.updateStatus(GenerationStatus.CANCELLED);
            releaseExactReservedCredit(target);
        }
        if (target.expectedStatus() == ReferenceGuideGenerationOperationStatus.ADMISSION_PENDING) {
            // Explicitly approved one-shot deletion: its idempotency anchor is intentionally removed.
            operations.delete(operation);
        } else {
            operation.markTerminal(ReferenceGuideGenerationOperationStatus.CANCELLED);
        }
    }

    private void assertOperation(ReferenceGuideGenerationOperation operation, StaleWorkflowCleanupManifest.Target target) {
        if (operation.getStatus() != target.expectedStatus()
                || !target.userId().equals(operation.getUserId())
                || !target.projectId().equals(operation.getProjectId())
                || !target.referenceAnalysisId().equals(operation.getReferenceAnalysisId())
                || !target.startOutboxId().equals(operation.getStartProjectOutboxId())) {
            throw new IllegalStateException("operation manifest mismatch");
        }
        boolean admission = target.expectedStatus() == ReferenceGuideGenerationOperationStatus.ADMISSION_PENDING;
        if (admission && (operation.getGenerationRequestId() != null || operation.getCreditEventId() != null
                || operation.getRequestGenerationOutboxId() != null || target.generationRequestId() != null
                || target.creditEventId() != null || target.requestGenerationOutboxId() != null)) {
            throw new IllegalStateException("admission target must not contain generation links");
        }
        if (!admission && (target.expectedStatus() != ReferenceGuideGenerationOperationStatus.GENERATION_ENQUEUED
                || !target.generationRequestId().equals(operation.getGenerationRequestId())
                || !target.creditEventId().equals(operation.getCreditEventId())
                || !target.requestGenerationOutboxId().equals(operation.getRequestGenerationOutboxId()))) {
            throw new IllegalStateException("generation target manifest mismatch");
        }
    }

    private void deadLetterDispatchable(UUID outboxId, UUID projectId, ProjectWorkflowOutboxSignalType signalType) {
        ProjectWorkflowOutbox outbox = outboxes.findByIdForUpdate(outboxId)
                .orElseThrow(() -> new IllegalStateException("manifest outbox is missing"));
        if (!projectId.equals(outbox.getProjectId()) || outbox.getSignalType() != signalType) {
            throw new IllegalStateException("outbox correlation mismatch");
        }
        if (outbox.getStatus() == ProjectWorkflowOutboxStatus.DISPATCHING) {
            throw new IllegalStateException("outbox is dispatching; re-snapshot is required");
        }
        if (outbox.getStatus() == ProjectWorkflowOutboxStatus.PENDING
                || outbox.getStatus() == ProjectWorkflowOutboxStatus.FAILED) {
            outbox.markDeadLettered(REASON);
        }
    }

    private void releaseExactReservedCredit(StaleWorkflowCleanupManifest.Target target) {
        CreditEvent credit = credits.findByIdForUpdate(target.creditEventId())
                .orElseThrow(() -> new IllegalStateException("manifest credit is missing"));
        if (credit.getEventType() != CreditEventType.RESERVATION || credit.getStatus() != CreditEventStatus.RESERVED
                || !target.userId().equals(credit.getUserId())
                || !target.generationRequestId().equals(credit.getReferenceId())) {
            throw new IllegalStateException("credit correlation/status mismatch");
        }
        creditReservations.settle(target.creditEventId(), 0L,
                com.java.bukae.user.entity.credit.CreditSettlementReason.SYSTEM_FAILURE);
    }
}
