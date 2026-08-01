package com.java.bukae.project.service;

import com.java.bukae.project.entity.CommonReferenceAnalysis;
import com.java.bukae.project.entity.CommonReferenceAnalysisDispatch;
import com.java.bukae.project.entity.CommonReferenceAnalysisDispatchStatus;
import com.java.bukae.project.repository.CommonReferenceAnalysisDispatchRepository;
import com.java.bukae.project.workflow.ProjectWorkflowStartResult;
import com.java.bukae.project.workflow.common.CommonReferenceAnalysisTemporalGateway;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class CommonReferenceAnalysisDispatchService {
    private final CommonReferenceAnalysisDispatchRepository repository;
    private final CommonReferenceAnalysisTemporalGateway gateway;

    @Value("${app.temporal.enabled:false}")
    private boolean enabled;

    @Transactional
    public CommonReferenceAnalysisDispatch createPending(CommonReferenceAnalysis analysis, UUID userId,
                                                         String idempotencyKey, String requestHash,
                                                         Map<String, Object> input) {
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
        if (!enabled) return;
        recoverExpiredLeases();
        repository.findTop20ByStatusInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
                        List.of(CommonReferenceAnalysisDispatchStatus.PENDING, CommonReferenceAnalysisDispatchStatus.FAILED), LocalDateTime.now())
                .forEach(item -> dispatchById(item.getDispatchId()));
    }

    public void dispatchById(UUID dispatchId) {
        if (!enabled) return;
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

    @Transactional
    protected CommonReferenceAnalysisDispatch claim(UUID dispatchId) {
        CommonReferenceAnalysisDispatch dispatch = repository.findByIdForUpdate(dispatchId).orElse(null);
        if (dispatch == null || (!dispatch.isLeaseExpired(LocalDateTime.now())
                && dispatch.getStatus() != CommonReferenceAnalysisDispatchStatus.PENDING
                && dispatch.getStatus() != CommonReferenceAnalysisDispatchStatus.FAILED)) return null;
        dispatch.markDispatching(LocalDateTime.now());
        return dispatch;
    }

    @Transactional
    protected void markDispatched(UUID dispatchId, String runId) {
        repository.findByIdForUpdate(dispatchId).ifPresent(item -> item.markDispatched(runId, LocalDateTime.now()));
    }

    @Transactional
    protected void markFailed(UUID dispatchId, RuntimeException error) {
        repository.findByIdForUpdate(dispatchId).ifPresent(item -> item.markFailed(
                error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage(), LocalDateTime.now().plusSeconds(30)));
    }

    @Transactional
    protected void recoverExpiredLeases() {
        repository.findTop20ByStatusAndLeaseExpiresAtLessThanEqualOrderByLeaseExpiresAtAsc(
                        CommonReferenceAnalysisDispatchStatus.DISPATCHING, LocalDateTime.now())
                .forEach(item -> repository.findByIdForUpdate(item.getDispatchId()).ifPresent(
                        locked -> locked.markLeaseExpired(LocalDateTime.now())));
    }

    private void dispatchByIdAfterCommit(UUID dispatchId) {
        org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                new org.springframework.transaction.support.TransactionSynchronization() {
                    @Override public void afterCommit() { dispatchById(dispatchId); }
                });
    }
}
