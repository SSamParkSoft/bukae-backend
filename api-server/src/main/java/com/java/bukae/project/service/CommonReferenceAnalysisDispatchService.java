package com.java.bukae.project.service;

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
import com.java.bukae.user.service.credit.CreditService;
import com.java.bukae.user.entity.credit.CreditEvent;
import com.java.bukae.user.entity.credit.CreditEventStatus;
import com.java.bukae.user.entity.credit.CreditEventType;
import com.java.bukae.user.entity.credit.CreditSettlementReason;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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

@Slf4j
@Service
public class CommonReferenceAnalysisDispatchService {
    private final CommonReferenceAnalysisDispatchRepository repository;
    private final CommonReferenceAnalysisRepository analysisRepository;
    private final CommonReferenceAnalysisTemporalGateway gateway;
    private final PlatformTransactionManager transactionManager;
    private final CreditService creditService;

    public CommonReferenceAnalysisDispatchService(CommonReferenceAnalysisDispatchRepository repository,
                                                  CommonReferenceAnalysisRepository analysisRepository,
                                                  CommonReferenceAnalysisTemporalGateway gateway,
                                                  PlatformTransactionManager transactionManager,
                                                  CreditService creditService) {
        this.repository = repository;
        this.analysisRepository = analysisRepository;
        this.gateway = gateway;
        this.transactionManager = transactionManager;
        this.creditService = creditService;
    }

    @Value("${app.temporal.enabled:false}")
    private boolean enabled;

    @Value("${app.temporal.reference-ideation-enabled:false}")
    private boolean referenceIdeationEnabled;

    @Transactional
    public CommonReferenceAnalysisDispatch createPending(CommonReferenceAnalysis analysis, UUID userId,
                                                         String idempotencyKey, String requestHash,
                                                         Map<String, Object> input) {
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
        try {
            ProjectWorkflowStartResult started = gateway.startWorkflow(dispatch.getWorkflowInput(), dispatch.getWorkflowId());
            markDispatched(dispatchId, started.runId());
        } catch (RuntimeException error) {
            markFailed(dispatchId, error);
            log.warn("Common Reference workflow dispatch failed: dispatch_id={}", dispatchId, error);
        }
    }

    private CommonReferenceAnalysisDispatch claim(UUID dispatchId) {
        return newTransaction().execute(status -> {
            CommonReferenceAnalysisDispatch dispatch = repository.findByIdForUpdate(dispatchId).orElse(null);
            if (dispatch == null || (!dispatch.isLeaseExpired(LocalDateTime.now())
                    && dispatch.getStatus() != CommonReferenceAnalysisDispatchStatus.PENDING
                    && dispatch.getStatus() != CommonReferenceAnalysisDispatchStatus.FAILED)) return null;
            dispatch.markDispatching(LocalDateTime.now());
            return dispatch;
        });
    }

    private void markDispatched(UUID dispatchId, String runId) {
        newTransaction().executeWithoutResult(status ->
                repository.findByIdForUpdate(dispatchId).ifPresent(item -> item.markDispatched(runId, LocalDateTime.now())));
    }

    private void markFailed(UUID dispatchId, RuntimeException error) {
        newTransaction().executeWithoutResult(status -> {
            CommonReferenceAnalysisDispatch dispatch = repository.findById(dispatchId).orElse(null);
            if (dispatch == null) return;
            CommonReferenceAnalysis analysis = analysisRepository
                    .findByCommonAnalysisIdAndUserIdForUpdate(dispatch.getCommonAnalysisId(), dispatch.getUserId()).orElse(null);
            // Keep the project -> work item -> credit lock order for terminal
            // dispatch failures. Legacy rows are never charged or refunded.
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
                creditService.refundCreditIfPresent(analysis.getCommonAnalysisId())
                        .ifPresent(event -> validateDeadLetterRefund(event, analysis));
            }
        });
    }

    private void validateDeadLetterRefund(CreditEvent event, CommonReferenceAnalysis analysis) {
        if (event.getStatus() != CreditEventStatus.SETTLED
                || !java.util.Objects.equals(event.getCommittedAmount(), 0L)
                || !java.util.Objects.equals(event.getReleasedAmount(), event.getRequestedAmount())
                || event.getSettlementReason() != CreditSettlementReason.SYSTEM_FAILURE
                || event.getEventType() != CreditEventType.RESERVATION
                || !analysis.getCommonAnalysisId().equals(event.getReferenceId())
                || !analysis.getUserId().equals(event.getUserId())) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
    }

    private void recoverExpiredLeases() {
        repository.findTop20ExpiredEligibleByStatusAndLeaseExpiresAtLessThanEqualOrderByLeaseExpiresAtAsc(
                        List.of(CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1),
                        CommonReferenceAnalysisDispatchStatus.DISPATCHING, LocalDateTime.now(),
                        org.springframework.data.domain.PageRequest.of(0, 20))
                .forEach(item -> newTransaction().executeWithoutResult(status ->
                        repository.findByIdForUpdate(item.getDispatchId()).ifPresent(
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
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return transaction;
    }

    private void dispatchByIdAfterCommit(UUID dispatchId) {
        org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                new org.springframework.transaction.support.TransactionSynchronization() {
                    @Override public void afterCommit() { dispatchById(dispatchId); }
                });
    }
}
