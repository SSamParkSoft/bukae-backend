package com.java.bukae.project.service;

import com.java.bukae.project.persistence.DbWriteBoundary;
import com.java.bukae.project.persistence.DbWriteGate;
import com.java.bukae.project.persistence.DbWriteBusyException;
import com.java.bukae.project.persistence.DbWriteTransactionTemplate;
import com.java.bukae.project.persistence.PersistenceTimeBudget;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.entity.CommonReferenceAnalysis;
import com.java.bukae.project.entity.CommonReferenceAnalysisStatus;
import com.java.bukae.project.entity.CommonReferenceAnalysisDispatch;
import com.java.bukae.project.entity.CommonReferenceAnalysisDispatchStatus;
import com.java.bukae.project.repository.CommonReferenceAnalysisDispatchRepository;
import com.java.bukae.project.repository.CommonReferenceAnalysisRepository;
import com.java.bukae.project.workflow.ProjectWorkflowStartResult;
import com.java.bukae.project.workflow.common.CommonReferenceAnalysisTemporalGateway;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.plan.PlanAccessService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;

@Slf4j
@Service
public class CommonReferenceAnalysisDispatchService {
    private final CommonReferenceAnalysisDispatchRepository repository;
    private final CommonReferenceAnalysisRepository analysisRepository;
    private final CommonReferenceAnalysisTemporalGateway gateway;
    private final PlatformTransactionManager transactionManager;
    private final DbWriteGate dbWriteGate;
    private final PersistenceTimeBudget persistenceTimeBudget;
    private final AccountLifecycleFence accountLifecycleFence;
    private final PlanAccessService planAccessService;
    private final Executor dispatchExecutor;

    public CommonReferenceAnalysisDispatchService(CommonReferenceAnalysisDispatchRepository repository,
                                                  CommonReferenceAnalysisRepository analysisRepository,
                                                  CommonReferenceAnalysisTemporalGateway gateway,
                                                  PlatformTransactionManager transactionManager,
                                                  AccountLifecycleFence accountLifecycleFence,
                                                  PlanAccessService planAccessService,
                                                  @Qualifier("apiExecutor") Executor dispatchExecutor,
                                                  DbWriteGate dbWriteGate, PersistenceTimeBudget persistenceTimeBudget) {
        this.repository = repository;
        this.analysisRepository = analysisRepository;
        this.gateway = gateway;
        this.transactionManager = transactionManager;
        this.dbWriteGate = dbWriteGate;
        this.persistenceTimeBudget = persistenceTimeBudget;
        this.accountLifecycleFence = accountLifecycleFence;
        this.planAccessService = planAccessService;
        this.dispatchExecutor = dispatchExecutor;
    }

    @Value("${app.temporal.enabled:false}")
    private boolean enabled;

    @Value("${app.temporal.reference-ideation-enabled:false}")
    private boolean referenceIdeationEnabled;

    @DbWriteBoundary
    @Transactional(timeout = PersistenceTimeBudget.HTTP_TRANSACTION_TIMEOUT_SECONDS)
    public CommonReferenceAnalysisDispatch createPending(CommonReferenceAnalysis analysis, UUID userId,
                                                         String idempotencyKey, String requestHash,
                                                         Map<String, Object> input) {
        persistenceTimeBudget.applyHttp();
        if (analysis == null || !CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1.equals(analysis.getContractVersion())
                || !isDispatchReady()) {
            throw new IllegalStateException("common reference dispatch is fenced");
        }
        return repository.findByCommonAnalysisId(analysis.getCommonAnalysisId()).orElseGet(() -> {
            CommonReferenceAnalysisDispatch saved = repository.save(CommonReferenceAnalysisDispatch.pending(
                    analysis.getCommonAnalysisId(), userId, idempotencyKey, requestHash,
                    "common-reference-analysis:" + analysis.getCommonAnalysisId(), input));
            if (enabled) dispatchByIdAfterCommit(saved.getDispatchId());
            return saved;
        });
    }

    @Scheduled(fixedDelayString = "${app.temporal.reference-dispatch-interval-ms:5000}")
    public void dispatchDue() {
        if (!isDispatchReady()) return;
        recoverExpiredLeases();
        List<String> enabledContracts = List.of(CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1);
        repository.findTop20EligibleByStatusInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
                        enabledContracts,
                        List.of(CommonReferenceAnalysisDispatchStatus.PENDING, CommonReferenceAnalysisDispatchStatus.FAILED),
                        LocalDateTime.now(), org.springframework.data.domain.PageRequest.of(0, 20))
                .forEach(item -> dispatchById(item.getDispatchId()));
    }

    public void dispatchById(UUID dispatchId) {
        if (!isDispatchReadyFor(dispatchId)) return;
        CommonReferenceAnalysisDispatch dispatch = claim(dispatchId);
        if (dispatch == null) return;
        ProjectWorkflowStartResult started;
        try {
            started = gateway.startWorkflow(dispatch.getWorkflowInput(), dispatch.getWorkflowId());
        } catch (DbWriteBusyException busy) {
            log.debug("Dispatch workflow start deferred: dispatch_id={}", dispatchId);
            return;
        } catch (RuntimeException error) {
            markFailed(dispatchId, error);
            log.warn("Common Reference workflow dispatch failed: dispatch_id={}", dispatchId, error);
            return;
        }
        try {
            markDispatched(dispatchId, started.runId());
        } catch (RuntimeException acknowledgementFailure) {
            // The confirmed Temporal start remains authoritative despite a failed DB acknowledgement.
            log.warn("Common Reference workflow start acknowledgement deferred: dispatch_id={} failure_type={}",
                    dispatchId, acknowledgementFailure.getClass().getSimpleName());
        }
    }

    private CommonReferenceAnalysisDispatch claim(UUID dispatchId) {
        return newTransaction().execute(status -> {
            CommonReferenceAnalysisDispatch candidate = repository.findById(dispatchId).orElse(null);
            if (candidate == null) return null;
            accountLifecycleFence.requireActiveForAccountMutation(candidate.getUserId());
            CommonReferenceAnalysis analysis = analysisRepository
                    .findByCommonAnalysisIdAndUserIdForUpdate(
                            candidate.getCommonAnalysisId(), candidate.getUserId()).orElse(null);
            if (analysis == null || analysis.getStatus() == CommonReferenceAnalysisStatus.COMPLETED
                    || analysis.getStatus() == CommonReferenceAnalysisStatus.FAILED
                    || analysis.getStatus() == CommonReferenceAnalysisStatus.EXPIRED) return null;
            planAccessService.requireAdmitted(candidate.getUserId(), candidate.getCommonAnalysisId());
            CommonReferenceAnalysisDispatch dispatch = repository.findByIdForUpdate(dispatchId).orElse(null);
            if (dispatch == null || (!dispatch.isLeaseExpired(LocalDateTime.now())
                    && dispatch.getStatus() != CommonReferenceAnalysisDispatchStatus.PENDING
                    && dispatch.getStatus() != CommonReferenceAnalysisDispatchStatus.FAILED)) return null;
            dispatch.markDispatching(LocalDateTime.now());
            return dispatch;
        });
    }

    private void markDispatched(UUID dispatchId, String runId) {
        newTransaction().executeWithoutResult(status -> {
            if (lockAccount(dispatchId).isEmpty()) return;
            repository.findByIdForUpdate(dispatchId).ifPresent(item -> item.markDispatched(runId, LocalDateTime.now()));
        });
    }

    private void markFailed(UUID dispatchId, RuntimeException error) {
        newTransaction().executeWithoutResult(status -> {
            CommonReferenceAnalysisDispatch dispatch = repository.findById(dispatchId).orElse(null);
            if (dispatch == null) return;
            accountLifecycleFence.requireActiveForAccountMutation(dispatch.getUserId());
            CommonReferenceAnalysis analysis = analysisRepository
                    .findByCommonAnalysisIdAndUserIdForUpdate(dispatch.getCommonAnalysisId(), dispatch.getUserId()).orElse(null);
            CommonReferenceAnalysisDispatch locked = repository.findByIdForUpdate(dispatchId).orElse(null);
            if (locked == null) return;
            boolean deadLettered = locked.markFailed(
                    error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage(),
                    LocalDateTime.now().plusSeconds(30));
            if (deadLettered && analysis != null
                    && CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1.equals(analysis.getContractVersion())
                    && analysis.getStatus() != CommonReferenceAnalysisStatus.COMPLETED
                    && analysis.getStatus() != CommonReferenceAnalysisStatus.FAILED
                    && analysis.getStatus() != CommonReferenceAnalysisStatus.EXPIRED) {
                analysis.fail(com.java.bukae.project.entity.ReferenceFailure.INTERNAL);
                planAccessService.fail(analysis.getUserId(), analysis.getCommonAnalysisId());
            }
        });
    }

    private void recoverExpiredLeases() {
        repository.findTop20ExpiredEligibleByStatusAndLeaseExpiresAtLessThanEqualOrderByLeaseExpiresAtAsc(
                        List.of(CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1),
                        CommonReferenceAnalysisDispatchStatus.DISPATCHING, LocalDateTime.now(),
                        org.springframework.data.domain.PageRequest.of(0, 20))
                .forEach(item -> newTransaction().executeWithoutResult(status ->
                        lockAccount(item.getDispatchId()).flatMap(ignored -> repository.findByIdForUpdate(item.getDispatchId())).ifPresent(
                                locked -> locked.markLeaseExpired(LocalDateTime.now()))));
    }

    private boolean isDispatchReady() { return enabled && referenceIdeationEnabled; }

    private boolean isDispatchReadyFor(UUID dispatchId) {
        if (!isDispatchReady()) return false;
        return repository.findById(dispatchId)
                .map(item -> isDispatchReady()
                        && item.getWorkflowInput() != null
                        && CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1.equals(
                        String.valueOf(item.getWorkflowInput().get("contractVersion"))))
                .orElse(false);
    }

    private TransactionTemplate newTransaction() {
        TransactionTemplate transaction = new DbWriteTransactionTemplate(transactionManager, dbWriteGate, persistenceTimeBudget);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return transaction;
    }

    private java.util.Optional<CommonReferenceAnalysisDispatch> lockAccount(UUID dispatchId) {
        java.util.Optional<CommonReferenceAnalysisDispatch> dispatch = repository.findById(dispatchId);
        dispatch.ifPresent(item -> accountLifecycleFence.requireActiveForAccountMutation(item.getUserId()));
        return dispatch;
    }

    private void enqueueDispatch(UUID dispatchId) {
        try {
            dispatchExecutor.execute(() -> {
                try {
                    dispatchById(dispatchId);
                } catch (RuntimeException error) {
                    log.warn("Common Reference workflow dispatch task failed: dispatch_id={} failure_type={}",
                            dispatchId, error.getClass().getSimpleName());
                }
            });
        } catch (RuntimeException error) {
            log.warn("Common Reference workflow dispatch enqueue failed: dispatch_id={} failure_type={}",
                    dispatchId, error.getClass().getSimpleName());
        }
    }

    private void dispatchByIdAfterCommit(UUID dispatchId) {
        if (!org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            enqueueDispatch(dispatchId);
            return;
        }
        org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                new org.springframework.transaction.support.TransactionSynchronization() {
                    @Override public void afterCommit() { enqueueDispatch(dispatchId); }
                });
    }
}
