package com.java.bukae.project.service;

import com.java.bukae.project.persistence.DbWriteBoundary;
import com.java.bukae.project.persistence.DbWriteGate;
import com.java.bukae.project.persistence.DbWriteBusyException;
import com.java.bukae.project.persistence.DbWriteTransactionTemplate;
import com.java.bukae.project.persistence.PersistenceTimeBudget;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.entity.ReferenceAnalysisDispatch;
import com.java.bukae.project.entity.ReferenceAnalysisDispatchStatus;
import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import com.java.bukae.project.repository.ReferenceAnalysisDispatchRepository;
import com.java.bukae.project.repository.ReferenceAnalysisRepository;
import com.java.bukae.project.workflow.ProjectWorkflowStartResult;
import com.java.bukae.project.workflow.ReferenceAnalysisDispatchReadiness;
import com.java.bukae.project.workflow.reference.ReferenceAnalysisPipelineRequest;
import com.java.bukae.project.workflow.reference.ReferenceAnalysisTemporalGateway;
import com.java.bukae.project.workflow.reference.ReferenceDispatchFailure;
import com.java.bukae.project.workflow.reference.ReferenceIntelligenceTemporalContract;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.plan.PlanAccessService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;

@Slf4j
@Service
public class ReferenceAnalysisDispatchService {

    private final ReferenceAnalysisDispatchRepository dispatchRepository;
    private final ReferenceAnalysisRepository referenceAnalysisRepository;
    private final ReferenceAnalysisTemporalGateway temporalGateway;
    private final ObjectMapper objectMapper;
    private final PlatformTransactionManager transactionManager;
    private final DbWriteGate dbWriteGate;
    private final PersistenceTimeBudget persistenceTimeBudget;
    private final AccountLifecycleFence accountLifecycleFence;
    private final PlanAccessService planAccessService;
    private final ReferenceAnalysisDispatchReadiness readiness;
    private final Executor dispatchExecutor;

    public ReferenceAnalysisDispatchService(ReferenceAnalysisDispatchRepository dispatchRepository,
                                            ReferenceAnalysisRepository referenceAnalysisRepository,
                                            ReferenceAnalysisTemporalGateway temporalGateway,
                                            ObjectMapper objectMapper,
                                            PlatformTransactionManager transactionManager,
                                            AccountLifecycleFence accountLifecycleFence,
                                            PlanAccessService planAccessService,
                                            ReferenceAnalysisDispatchReadiness readiness,
                                            @Qualifier("apiExecutor") Executor dispatchExecutor,
                                                  DbWriteGate dbWriteGate, PersistenceTimeBudget persistenceTimeBudget) {
        this.dispatchRepository = dispatchRepository;
        this.referenceAnalysisRepository = referenceAnalysisRepository;
        this.temporalGateway = temporalGateway;
        this.objectMapper = objectMapper;
        this.transactionManager = transactionManager;
        this.dbWriteGate = dbWriteGate;
        this.persistenceTimeBudget = persistenceTimeBudget;
        this.accountLifecycleFence = accountLifecycleFence;
        this.planAccessService = planAccessService;
        this.readiness = readiness;
        this.dispatchExecutor = dispatchExecutor;
    }

    @Value("${app.temporal.enabled:false}")
    private boolean enabled;

    @DbWriteBoundary
    @Transactional(timeout = PersistenceTimeBudget.HTTP_TRANSACTION_TIMEOUT_SECONDS)
    public ReferenceAnalysisDispatch createPending(ReferenceAnalysis analysis) {
        persistenceTimeBudget.applyHttp();
        ReferenceAnalysisDispatch existing = dispatchRepository
                .findByReferenceAnalysisId(analysis.getReferenceAnalysisId())
                .orElse(null);
        if (existing != null) {
            return existing;
        }
        Map<String, Object> input = workflowInput(analysis);
        String requestHash = hash(input);
        input.put("requestHash", requestHash);
        String workflowId = "reference-analysis:" + analysis.getReferenceAnalysisId();
        ReferenceAnalysisDispatch dispatch = ReferenceAnalysisDispatch.pending(
                analysis.getReferenceAnalysisId(),
                analysis.getUserId(),
                analysis.getIdempotencyKey(),
                requestHash,
                workflowId,
                input
        );
        ReferenceAnalysisDispatch saved = dispatchRepository.save(dispatch);
        registerAfterCommit(saved.getDispatchId());
        return saved;
    }

    @Scheduled(fixedDelayString = "${app.temporal.reference-dispatch-interval-ms:5000}")
    public void dispatchDue() {
        if (!enabled || !readiness.isDispatchEnabled()) {
            return;
        }
        recoverExpiredLeases();
        dispatchRepository.findTop20ByStatusInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
                        List.of(ReferenceAnalysisDispatchStatus.PENDING, ReferenceAnalysisDispatchStatus.FAILED),
                        LocalDateTime.now())
                .forEach(item -> dispatchById(item.getDispatchId()));
    }

    public void dispatchById(UUID dispatchId) {
        if (!enabled || !readiness.isDispatchEnabled()) {
            return;
        }
        DispatchCommand command = claim(dispatchId);
        if (command == null) {
            return;
        }
        ProjectWorkflowStartResult result;
        try {
            result = temporalGateway.startWorkflow(command.request());
        } catch (DbWriteBusyException busy) {
            log.debug("Dispatch workflow start deferred: dispatch_id={}", dispatchId);
            return;
        } catch (RuntimeException exception) {
            boolean deadLettered = markFailed(dispatchId, exception);
            log.warn("Reference workflow dispatch failed: dispatch_id={} reference_analysis_id={} dead_lettered={}",
                    dispatchId, command.request().referenceAnalysisId(), deadLettered, exception);
            return;
        }
        try {
            markDispatched(dispatchId, result.runId());
        } catch (RuntimeException acknowledgementFailure) {
            // Temporal already confirmed the start. A lost DB acknowledgement cannot prove failure.
            // Keep the durable lease for retry/recovery; never consume a failure attempt or plan usage.
            log.warn("Reference workflow start acknowledgement deferred: dispatch_id={} failure_type={}",
                    dispatchId, acknowledgementFailure.getClass().getSimpleName());
        }
    }

    public Map<String, Object> workflowInput(ReferenceAnalysis analysis) {
        List<UUID> categoryIds = analysis.getCategories().stream()
                .map(category -> category.getCategoryId())
                .sorted(Comparator.comparing(UUID::toString))
                .toList();
        Map<String, Object> source = new LinkedHashMap<>();
        source.put("originalUrl", analysis.getSourceUrl());
        source.put("platform", analysis.getPlatform());
        source.put("platformVideoId", analysis.getPlatformVideoId());
        source.put("title", analysis.getTitle());
        source.put("memo", analysis.getMemo());
        source.put("categoryIds", categoryIds);
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("schemaVersion", ReferenceIntelligenceTemporalContract.WORKFLOW_INPUT_VERSION);
        input.put("contractVersion", requireV3(analysis));
        input.put("referenceAnalysisId", analysis.getReferenceAnalysisId());
        input.put("sourceId", analysis.getSourceId());
        input.put("userId", analysis.getUserId());
        input.put("source", source);
        input.put("requestHash", "");
        input.put("workflowId", "reference-analysis:" + analysis.getReferenceAnalysisId());
        return input;
    }

    private String requireV3(ReferenceAnalysis analysis) {
        if (!ReferenceAnalysis.CONTRACT_VERSION_V3.equals(analysis.getContractVersion())) {
            throw new IllegalStateException("reference analysis contract version is not dispatchable");
        }
        return analysis.getContractVersion();
    }

    private String hash(Map<String, Object> input) {
        try {
            Map<String, Object> canonical = new LinkedHashMap<>(input);
            canonical.remove("requestHash");
            byte[] bytes = objectMapper.writeValueAsString(canonical).getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (JsonProcessingException | java.security.NoSuchAlgorithmException exception) {
            throw new IllegalStateException("reference dispatch request hash failed", exception);
        }
    }

    private DispatchCommand claim(UUID dispatchId) {
        TransactionTemplate transaction = newDispatchTransactionTemplate();
        return transaction.execute(status -> {
            ReferenceAnalysisDispatch candidate = dispatchRepository.findById(dispatchId).orElse(null);
            if (candidate == null) return null;
            accountLifecycleFence.requireActiveForAccountMutation(candidate.getUserId());
            ReferenceAnalysis analysis = referenceAnalysisRepository
                    .findByReferenceAnalysisIdAndUserIdForUpdate(
                            candidate.getReferenceAnalysisId(), candidate.getUserId())
                    .orElse(null);
            if (analysis == null || analysis.isTerminal()) return null;
            planAccessService.requireAdmitted(candidate.getUserId(), candidate.getReferenceAnalysisId());
            return dispatchRepository.findByIdForUpdate(dispatchId)
                    .filter(dispatch -> dispatch.isDispatchable(LocalDateTime.now()))
                    .map(dispatch -> {
                        dispatch.markDispatching(LocalDateTime.now());
                        dispatchRepository.save(dispatch);
                        ReferenceAnalysisPipelineRequest request = objectMapper.convertValue(
                                dispatch.getWorkflowInput(), ReferenceAnalysisPipelineRequest.class);
                        return new DispatchCommand(request);
                    })
                    .orElse(null);
        });
    }

    private void recoverExpiredLeases() {
        LocalDateTime now = LocalDateTime.now();
        dispatchRepository.findTop20ByStatusAndLeaseExpiresAtLessThanEqualOrderByLeaseExpiresAtAsc(
                        ReferenceAnalysisDispatchStatus.DISPATCHING, now)
                .forEach(item -> newDispatchTransactionTemplate().executeWithoutResult(status ->
                        lockAccount(item.getDispatchId())
                                .flatMap(ignored -> dispatchRepository.findByIdForUpdate(item.getDispatchId()))
                                .filter(dispatch -> dispatch.isLeaseExpired(now))
                                .ifPresent(dispatch -> dispatchRepository.saveAndFlush(markLeaseExpired(dispatch, now)))
                ));
    }

    private ReferenceAnalysisDispatch markLeaseExpired(ReferenceAnalysisDispatch dispatch, LocalDateTime now) {
        dispatch.markLeaseExpired(now);
        return dispatch;
    }

    private void markDispatched(UUID dispatchId, String runId) {
        newDispatchTransactionTemplate().executeWithoutResult(status -> {
            if (lockAccount(dispatchId).isEmpty()) return;
            dispatchRepository.findByIdForUpdate(dispatchId).ifPresent(dispatch -> {
                    dispatch.markDispatched(runId, LocalDateTime.now());
                    dispatchRepository.save(dispatch);
                });
        });
    }

    private boolean markFailed(UUID dispatchId, RuntimeException exception) {
        return Boolean.TRUE.equals(newDispatchTransactionTemplate().execute(status -> {
            ReferenceAnalysisDispatch candidate = dispatchRepository.findById(dispatchId).orElse(null);
            if (candidate == null) return false;
            accountLifecycleFence.requireActiveForAccountMutation(candidate.getUserId());
            ReferenceAnalysis analysis = referenceAnalysisRepository
                    .findByReferenceAnalysisIdAndUserIdForUpdate(
                            candidate.getReferenceAnalysisId(), candidate.getUserId())
                    .orElse(null);
            return dispatchRepository.findByIdForUpdate(dispatchId).map(dispatch -> {
                    boolean deadLettered = dispatch.markFailed(sanitizedFailure(exception),
                            LocalDateTime.now().plusSeconds(Math.min(300L, 5L * (1L << Math.min(dispatch.getAttemptCount(), 5)))));
                    dispatchRepository.save(dispatch);
                    if (deadLettered && analysis != null && !analysis.isTerminal()) {
                        analysis.fail(com.java.bukae.project.entity.ReferenceFailure.INTERNAL);
                        referenceAnalysisRepository.save(analysis);
                        planAccessService.fail(analysis.getUserId(), analysis.getReferenceAnalysisId());
                    }
                    return deadLettered;
                }).orElse(false);
        }));
    }

    private java.util.Optional<ReferenceAnalysisDispatch> lockAccount(UUID dispatchId) {
        java.util.Optional<ReferenceAnalysisDispatch> dispatch = dispatchRepository.findById(dispatchId);
        dispatch.ifPresent(item -> accountLifecycleFence.requireActiveForAccountMutation(item.getUserId()));
        return dispatch;
    }

    private void registerAfterCommit(UUID dispatchId) {
        if (!enabled || !readiness.isDispatchEnabled()) {
            return;
        }
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            enqueueDispatch(dispatchId);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                enqueueDispatch(dispatchId);
            }
        });
    }

    private void enqueueDispatch(UUID dispatchId) {
        try {
            dispatchExecutor.execute(() -> {
                try {
                    dispatchById(dispatchId);
                } catch (RuntimeException exception) {
                    log.warn("Reference workflow dispatch task failed: dispatch_id={} failure={}",
                            dispatchId, sanitizedFailure(exception));
                }
            });
        } catch (RuntimeException exception) {
            log.warn("Reference workflow dispatch enqueue failed: dispatch_id={} failure={}",
                    dispatchId, sanitizedFailure(exception));
        }
    }

    private TransactionTemplate newDispatchTransactionTemplate() {
        TransactionTemplate transaction = new DbWriteTransactionTemplate(transactionManager, dbWriteGate, persistenceTimeBudget);
        // afterCommit callbacks run before Spring fully clears the committing transaction resources.
        // A fresh transaction is required before executing pessimistic locks or status writes.
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return transaction;
    }

    private String rootMessage(Throwable error) {
        Throwable current = error;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current.getMessage() != null ? current.getMessage() : current.getClass().getSimpleName();
    }

    private String sanitizedFailure(RuntimeException error) {
        if (error instanceof ReferenceDispatchFailure classified) {
            return "code=" + classified.code().name();
        }
        return "code=" + ReferenceDispatchFailure.Code.UNKNOWN_START_RESULT.name();
    }

    private record DispatchCommand(ReferenceAnalysisPipelineRequest request) {
    }
}
