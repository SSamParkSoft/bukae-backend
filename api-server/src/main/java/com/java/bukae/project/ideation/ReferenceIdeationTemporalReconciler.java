package com.java.bukae.project.ideation;

import com.java.bukae.project.persistence.DbWriteBoundary;
import com.java.bukae.project.persistence.DbWriteGate;
import com.java.bukae.project.persistence.DbWriteBusyException;
import com.java.bukae.project.persistence.DbWriteTransactionTemplate;
import com.java.bukae.project.persistence.PersistenceTimeBudget;
import com.java.bukae.project.entity.CommonReferenceAnalysis;
import com.java.bukae.project.entity.CommonReferenceAnalysisDispatch;
import com.java.bukae.project.entity.CommonReferenceAnalysisDispatchStatus;
import com.java.bukae.project.entity.CommonReferenceAnalysisStatus;
import com.java.bukae.project.repository.CommonReferenceAnalysisDispatchRepository;
import com.java.bukae.project.repository.CommonReferenceAnalysisRepository;
import com.java.bukae.project.workflow.TemporalWorkflowProperties;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import io.temporal.api.common.v1.WorkflowExecution;
import io.temporal.api.enums.v1.WorkflowExecutionStatus;
import io.temporal.api.workflowservice.v1.DescribeWorkflowExecutionRequest;
import io.temporal.api.workflowservice.v1.DescribeWorkflowExecutionResponse;
import io.temporal.serviceclient.WorkflowServiceStubs;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Optional;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Reconciles only admitted, non-terminal ideations whose Temporal execution has a
 * definitive terminal failure. Transport errors and missing executions remain
 * unresolved because they cannot prove that work did not complete.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReferenceIdeationTemporalReconciler {
    private static final int BATCH_SIZE = 20;

    private final CommonReferenceAnalysisRepository analysisRepository;
    private final CommonReferenceAnalysisDispatchRepository dispatchRepository;
    private final ReferenceIdeationService ideationService;
    private final ObjectProvider<WorkflowServiceStubs> workflowServiceStubsProvider;
    private final TemporalWorkflowProperties temporalProperties;
    private final PlatformTransactionManager transactionManager;
    private final DbWriteGate dbWriteGate;
    private final PersistenceTimeBudget persistenceTimeBudget;
    private final AccountLifecycleFence accountLifecycleFence;
    private LocalDateTime sweepCutoff;
    private LocalDateTime lastCreatedAt;
    private UUID lastId;

    @Scheduled(fixedDelayString = "${app.temporal.reference-ideation-reconcile-interval-ms:60000}")
    public void reconcileScheduled() {
        reconcileBatch();
    }

    synchronized void reconcileBatch() {
        WorkflowServiceStubs stubs = workflowServiceStubsProvider.getIfAvailable();
        if (stubs == null) return;
        if (sweepCutoff == null) sweepCutoff = LocalDateTime.now();
        List<CommonReferenceAnalysis> candidates = analysisRepository.findTopAdmittedIdeationCandidates(
                CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1,
                List.of(CommonReferenceAnalysisStatus.QUEUED, CommonReferenceAnalysisStatus.ANALYZING,
                        CommonReferenceAnalysisStatus.PERSISTING),
                sweepCutoff, lastCreatedAt, lastId, PageRequest.of(0, BATCH_SIZE));
        for (CommonReferenceAnalysis candidate : candidates) {
            lastCreatedAt = candidate.getCreatedAt();
            lastId = candidate.getCommonAnalysisId();
            try {
                reconcileOne(stubs, candidate);
            } catch (RuntimeException conflict) {
                log.warn("Temporal ideation reconciliation deferred: ideation_id={}",
                        candidate.getCommonAnalysisId(), conflict);
            }
        }
        if (candidates.size() < BATCH_SIZE) resetSweep();
    }

    private void resetSweep() {
        sweepCutoff = null;
        lastCreatedAt = null;
        lastId = null;
    }

    private void reconcileOne(WorkflowServiceStubs stubs, CommonReferenceAnalysis candidate) {
        CommonReferenceAnalysisDispatch dispatch = dispatchRepository
                .findByCommonAnalysisId(candidate.getCommonAnalysisId()).orElse(null);
        if (dispatch == null || dispatch.getLastRunId() == null || dispatch.getLastRunId().isBlank()) return;
        Optional<WorkflowExecutionStatus> status = describe(stubs, dispatch);
        if (status.isEmpty() || !isDefinitiveFailure(status.get())) return;

        newTransaction().executeWithoutResult(transactionStatus -> {
            accountLifecycleFence.requireActiveForAccountMutation(candidate.getUserId());
            CommonReferenceAnalysis lockedAnalysis = analysisRepository
                    .findByCommonAnalysisIdAndUserIdForUpdate(candidate.getCommonAnalysisId(), candidate.getUserId())
                    .orElse(null);
            if (lockedAnalysis == null
                    || !CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1.equals(lockedAnalysis.getContractVersion())
                    || lockedAnalysis.getStatus() == CommonReferenceAnalysisStatus.COMPLETED
                    || lockedAnalysis.getStatus() == CommonReferenceAnalysisStatus.FAILED
                    || lockedAnalysis.getStatus() == CommonReferenceAnalysisStatus.EXPIRED) return;
            CommonReferenceAnalysisDispatch lockedDispatch = dispatchRepository
                    .findByCommonAnalysisIdForUpdate(candidate.getCommonAnalysisId()).orElse(null);
            if (lockedDispatch == null
                    || lockedDispatch.getStatus() != CommonReferenceAnalysisDispatchStatus.DISPATCHED
                    || !lockedDispatch.getWorkflowId().equals(dispatch.getWorkflowId())
                    || !dispatch.getLastRunId().equals(lockedDispatch.getLastRunId())
                    || !lockedDispatch.getRequestHash().equals(dispatch.getRequestHash())) return;
            // Reuse canonical callback and plan terminal fences.
            String failure = "EXPIRED";
            ideationService.recordIdeationFailure(
                    lockedAnalysis.getUserId(), lockedAnalysis.getCommonAnalysisId(), failure,
                    lockedDispatch.getWorkflowId(), lockedDispatch.getLastRunId(), lockedDispatch.getRequestHash());
        });
    }

    private Optional<WorkflowExecutionStatus> describe(WorkflowServiceStubs stubs,
                                                       CommonReferenceAnalysisDispatch dispatch) {
        try {
            DescribeWorkflowExecutionResponse response = stubs.blockingStub()
                    .withDeadlineAfter(5, java.util.concurrent.TimeUnit.SECONDS)
                    .describeWorkflowExecution(DescribeWorkflowExecutionRequest.newBuilder()
                            .setNamespace(temporalProperties.getNamespace())
                            .setExecution(WorkflowExecution.newBuilder()
                                    .setWorkflowId(dispatch.getWorkflowId())
                                    .setRunId(dispatch.getLastRunId())
                                    .build())
                            .build());
            if (!response.hasWorkflowExecutionInfo()
                    || !response.getWorkflowExecutionInfo().hasExecution()
                    || !dispatch.getWorkflowId().equals(response.getWorkflowExecutionInfo().getExecution().getWorkflowId())
                    || !dispatch.getLastRunId().equals(response.getWorkflowExecutionInfo().getExecution().getRunId())) {
                return Optional.empty();
            }
            return Optional.of(response.getWorkflowExecutionInfo().getStatus());
        } catch (RuntimeException uncertain) {
            log.debug("Temporal ideation reconciliation deferred: workflow_id={}", dispatch.getWorkflowId(), uncertain);
            return Optional.empty();
        }
    }

    private boolean isDefinitiveFailure(WorkflowExecutionStatus status) {
        return status == WorkflowExecutionStatus.WORKFLOW_EXECUTION_STATUS_TIMED_OUT
                || status == WorkflowExecutionStatus.WORKFLOW_EXECUTION_STATUS_CANCELED
                || status == WorkflowExecutionStatus.WORKFLOW_EXECUTION_STATUS_FAILED
                || status == WorkflowExecutionStatus.WORKFLOW_EXECUTION_STATUS_TERMINATED;
    }

    private TransactionTemplate newTransaction() {
        TransactionTemplate transaction = new DbWriteTransactionTemplate(transactionManager, dbWriteGate, persistenceTimeBudget);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return transaction;
    }
}
