package com.java.bukae.project.workflow.cleanup;

import com.java.bukae.project.entity.*;
import com.java.bukae.project.repository.*;
import com.java.bukae.user.entity.credit.CreditEvent;
import com.java.bukae.user.entity.credit.CreditEventStatus;
import com.java.bukae.user.entity.credit.CreditEventType;
import com.java.bukae.user.repository.credit.CreditEventRepository;
import com.java.bukae.user.service.credit.CreditReservationService;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class StaleWorkflowCleanupServiceTest {
    private final ReferenceGuideGenerationOperationRepository operations = mock();
    private final ProjectRepository projects = mock();
    private final ReferenceAnalysisRepository analyses = mock();
    private final GenerationRequestRepository generations = mock();
    private final ProjectWorkflowOutboxRepository outboxes = mock();
    private final CreditEventRepository credits = mock();
    private final CreditReservationService reservations = mock();
    private final StaleWorkflowCleanupService service = new StaleWorkflowCleanupService(
            operations, projects, analyses, generations, outboxes, credits, reservations);

    @Test
    void fencesOnlyTheThreeManifestTargetsAndDeadLettersPendingOrFailedOutboxes() {
        Fixture fixture = fixture(ProjectWorkflowOutboxStatus.PENDING);
        service.execute(fixture.manifest());

        fixture.outboxes().values().forEach(outbox -> verify(outbox).markDeadLettered(contains("approved stale")));
        verify(operations, times(1)).delete(any(ReferenceGuideGenerationOperation.class));
        long terminalWrites = fixture.operations().values().stream()
                .filter(operation -> mockingDetails(operation).getInvocations().stream()
                        .anyMatch(invocation -> invocation.getMethod().getName().equals("markTerminal"))).count();
        org.junit.jupiter.api.Assertions.assertEquals(2, terminalWrites);
        fixture.generations().values().forEach(generation -> verify(generation).updateStatus(GenerationStatus.CANCELLED));
        verify(reservations, times(2)).settle(any(), eq(0L), any());
    }

    @Test
    void dispatchingOutboxAbortsBeforeAnyTerminalOperationWrite() {
        Fixture fixture = fixture(ProjectWorkflowOutboxStatus.DISPATCHING);
        assertThrows(IllegalStateException.class, () -> service.execute(fixture.manifest()));
        fixture.operations().values().forEach(operation -> verify(operation, never()).markTerminal(any()));
        verify(reservations, never()).settle(any(), anyLong(), any());
    }

    private Fixture fixture(ProjectWorkflowOutboxStatus firstOutboxStatus) {
        Map<UUID, ReferenceGuideGenerationOperation> operationMap = new HashMap<>();
        Map<UUID, GenerationRequest> generationMap = new HashMap<>();
        Map<UUID, ProjectWorkflowOutbox> outboxMap = new HashMap<>();
        List<StaleWorkflowCleanupManifest.Target> targets = new ArrayList<>();
        for (int index = 0; index < 3; index++) {
            UUID operationId = new UUID(0L, index + 1L), userId = UUID.randomUUID(), projectId = UUID.randomUUID();
            UUID referenceId = UUID.randomUUID(), startOutboxId = UUID.randomUUID();
            boolean admission = index == 0;
            UUID generationId = admission ? null : UUID.randomUUID();
            UUID creditId = admission ? null : UUID.randomUUID();
            UUID generationOutboxId = admission ? null : UUID.randomUUID();
            ReferenceGuideGenerationOperationStatus status = admission
                    ? ReferenceGuideGenerationOperationStatus.ADMISSION_PENDING
                    : ReferenceGuideGenerationOperationStatus.GENERATION_ENQUEUED;
            ReferenceGuideGenerationOperation operation = mock();
            when(operation.getStatus()).thenReturn(status);
            when(operation.getUserId()).thenReturn(userId); when(operation.getProjectId()).thenReturn(projectId);
            when(operation.getReferenceAnalysisId()).thenReturn(referenceId); when(operation.getStartProjectOutboxId()).thenReturn(startOutboxId);
            when(operation.getGenerationRequestId()).thenReturn(generationId); when(operation.getCreditEventId()).thenReturn(creditId);
            when(operation.getRequestGenerationOutboxId()).thenReturn(generationOutboxId);
            operationMap.put(operationId, operation);
            when(operations.findForUpdate(operationId)).thenReturn(Optional.of(operation));
            when(projects.findByProjectIdAndUserIdForUpdate(projectId, userId)).thenReturn(Optional.of(mock(Project.class)));
            when(analyses.findByReferenceAnalysisIdAndUserIdForUpdate(referenceId, userId)).thenReturn(Optional.of(mock(ReferenceAnalysis.class)));
            outboxMap.put(startOutboxId, outbox(projectId, ProjectWorkflowOutboxSignalType.START_PROJECT,
                    index == 0 ? firstOutboxStatus : ProjectWorkflowOutboxStatus.FAILED));
            if (!admission) {
                outboxMap.put(generationOutboxId, outbox(projectId, ProjectWorkflowOutboxSignalType.REQUEST_GENERATION,
                        ProjectWorkflowOutboxStatus.PENDING));
                GenerationRequest generation = mock();
                when(generation.getReferenceAnalysisId()).thenReturn(referenceId);
                when(generation.getStatus()).thenReturn(GenerationStatus.PREPARING);
                generationMap.put(generationId, generation);
                when(generations.findForUpdateByGenerationRequestIdAndProjectId(generationId, projectId)).thenReturn(Optional.of(generation));
                CreditEvent credit = mock();
                when(credit.getEventType()).thenReturn(CreditEventType.RESERVATION);
                when(credit.getStatus()).thenReturn(CreditEventStatus.RESERVED);
                when(credit.getUserId()).thenReturn(userId); when(credit.getReferenceId()).thenReturn(generationId);
                when(credits.findByIdForUpdate(creditId)).thenReturn(Optional.of(credit));
            }
            targets.add(new StaleWorkflowCleanupManifest.Target(operationId, userId, projectId, referenceId, status,
                    generationId, creditId, startOutboxId, generationOutboxId));
        }
        outboxMap.forEach((id, outbox) -> when(outboxes.findByIdForUpdate(id)).thenReturn(Optional.of(outbox)));
        List<StaleWorkflowCleanupManifest.WorkflowTarget> workflows = List.of(
                new StaleWorkflowCleanupManifest.WorkflowTarget("project-a", "run-a", "ProjectWorkflow", "project-lifecycle"),
                new StaleWorkflowCleanupManifest.WorkflowTarget("project-b", "run-b", "ProjectWorkflow", "project-lifecycle"),
                new StaleWorkflowCleanupManifest.WorkflowTarget("project-c", "run-c", "ProjectWorkflow", "project-lifecycle"));
        return new Fixture(new StaleWorkflowCleanupManifest(targets, workflows), operationMap, generationMap, outboxMap);
    }

    private ProjectWorkflowOutbox outbox(UUID projectId, ProjectWorkflowOutboxSignalType signal,
                                          ProjectWorkflowOutboxStatus status) {
        ProjectWorkflowOutbox outbox = mock();
        when(outbox.getProjectId()).thenReturn(projectId); when(outbox.getSignalType()).thenReturn(signal);
        when(outbox.getStatus()).thenReturn(status); return outbox;
    }

    private record Fixture(StaleWorkflowCleanupManifest manifest, Map<UUID, ReferenceGuideGenerationOperation> operations,
                           Map<UUID, GenerationRequest> generations, Map<UUID, ProjectWorkflowOutbox> outboxes) { }
}
