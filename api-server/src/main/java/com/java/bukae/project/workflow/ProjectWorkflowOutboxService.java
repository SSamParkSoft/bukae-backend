package com.java.bukae.project.workflow;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.java.bukae.project.entity.ProjectWorkflowOutbox;
import com.java.bukae.project.entity.ProjectWorkflowOutboxSignalType;
import com.java.bukae.project.entity.ProjectWorkflowOutboxStatus;
import com.java.bukae.project.entity.ProjectStatus;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ProjectWorkflowOutboxRepository;
import com.java.bukae.project.workflow.dto.ProjectWorkflowApproveBriefSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowCreateGenerationSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowRequestBriefRevisionSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowStartRequest;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitBenchmarkSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitIntakeSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitPlanningMessageSignal;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class ProjectWorkflowOutboxService {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private final ProjectWorkflowOutboxRepository outboxRepository;
    private final ProjectRepository projectRepository;
    private final TemporalWorkflowGateway temporalWorkflowGateway;
    private final ObjectMapper objectMapper;
    private final PlatformTransactionManager transactionManager;

    @Value("${app.temporal.outbox.enabled:true}")
    private boolean enabled;

    @Value("${app.temporal.outbox.dispatch-lease-timeout-seconds:120}")
    private long dispatchLeaseTimeoutSeconds;

    @Value("${app.temporal.outbox.max-attempts:10}")
    private int maxAttempts;

    public UUID enqueue(ProjectWorkflowStartRequest request) {
        return enqueue(ProjectWorkflowOutboxSignalType.START_PROJECT, request.projectId(), request);
    }

    public UUID enqueue(ProjectWorkflowSubmitBenchmarkSignal signal) {
        return enqueue(ProjectWorkflowOutboxSignalType.SUBMIT_BENCHMARK, signal.projectId(), signal);
    }

    public UUID enqueue(ProjectWorkflowSubmitIntakeSignal signal) {
        return enqueue(ProjectWorkflowOutboxSignalType.SUBMIT_INTAKE, signal.projectId(), signal);
    }

    public UUID enqueue(ProjectWorkflowSubmitPlanningMessageSignal signal) {
        return enqueue(ProjectWorkflowOutboxSignalType.SUBMIT_PLANNING_MESSAGE, signal.projectId(), signal);
    }

    public UUID enqueue(ProjectWorkflowApproveBriefSignal signal) {
        return enqueue(ProjectWorkflowOutboxSignalType.APPROVE_BRIEF, signal.projectId(), signal);
    }

    public UUID enqueue(ProjectWorkflowRequestBriefRevisionSignal signal) {
        return enqueue(ProjectWorkflowOutboxSignalType.REQUEST_BRIEF_REVISION, signal.projectId(), signal);
    }

    public UUID enqueue(ProjectWorkflowCreateGenerationSignal signal) {
        return enqueue(ProjectWorkflowOutboxSignalType.REQUEST_GENERATION, signal.projectId(), signal);
    }

    @Scheduled(fixedDelayString = "${app.temporal.outbox.dispatch-interval-ms:5000}")
    public void dispatchDueOutbox() {
        if (!enabled) {
            return;
        }
        recoverStaleDispatchingItems();
        List<ProjectWorkflowOutbox> dueItems = outboxRepository
                .findTop20ByStatusInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
                        List.of(ProjectWorkflowOutboxStatus.PENDING, ProjectWorkflowOutboxStatus.FAILED),
                        LocalDateTime.now());
        for (ProjectWorkflowOutbox item : dueItems) {
            dispatchById(item.getOutboxId());
        }
    }

    private void recoverStaleDispatchingItems() {
        LocalDateTime staleBefore = LocalDateTime.now().minusSeconds(dispatchLeaseTimeoutSeconds);
        List<ProjectWorkflowOutbox> staleItems = outboxRepository
                .findTop20ByStatusAndUpdatedAtLessThanEqualOrderByUpdatedAtAsc(
                        ProjectWorkflowOutboxStatus.DISPATCHING,
                        staleBefore
                );
        for (ProjectWorkflowOutbox staleItem : staleItems) {
            TransactionTemplate tx = newDispatchTransactionTemplate();
            tx.executeWithoutResult(status -> outboxRepository.findByIdForUpdate(staleItem.getOutboxId())
                    .filter(outbox -> outbox.getStatus() == ProjectWorkflowOutboxStatus.DISPATCHING
                            && outbox.getUpdatedAt().isBefore(staleBefore.plusNanos(1)))
                    .ifPresent(outbox -> {
                        outbox.markLeaseExpired(LocalDateTime.now());
                        outboxRepository.save(outbox);
                        log.warn("Temporal outbox dispatch lease expired: outbox_id={} signal_type={} project_id={} attempt_count={}",
                                outbox.getOutboxId(),
                                outbox.getSignalType(),
                                outbox.getProjectId(),
                                outbox.getAttemptCount());
                    }));
        }
    }

    private UUID enqueue(ProjectWorkflowOutboxSignalType signalType, UUID projectId, Object signal) {
        Map<String, Object> payload = objectMapper.convertValue(signal, MAP_TYPE);
        String dedupeKey = buildDedupeKey(signalType, projectId, payload);

        Optional<ProjectWorkflowOutbox> existing = outboxRepository.findByDedupeKey(dedupeKey);
        if (existing.isPresent()) {
            return existing.get().getOutboxId();
        }

        ProjectWorkflowOutbox outbox = ProjectWorkflowOutbox.pending(projectId, signalType, dedupeKey, payload);
        try {
            outboxRepository.save(outbox);
        } catch (DataIntegrityViolationException duplicate) {
            return outboxRepository.findByDedupeKey(dedupeKey)
                    .map(ProjectWorkflowOutbox::getOutboxId)
                    .orElseThrow(() -> duplicate);
        }
        registerAfterCommitDispatch(outbox.getOutboxId());
        return outbox.getOutboxId();
    }

    private void registerAfterCommitDispatch(UUID outboxId) {
        if (!enabled) {
            return;
        }
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            dispatchById(outboxId);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                dispatchById(outboxId);
            }
        });
    }

    private void dispatchById(UUID outboxId) {
        DispatchCommand command = takeForDispatch(outboxId);
        if (command == null) {
            return;
        }

        try {
            if (dispatch(command)) {
                markDispatched(outboxId);
            }
        } catch (RuntimeException exception) {
            markFailed(outboxId, exception);
            log.warn("Temporal outbox dispatch failed: outbox_id={} signal_type={} project_id={}",
                    command.outboxId(), command.signalType(), command.projectId(), exception);
        }
    }

    private DispatchCommand takeForDispatch(UUID outboxId) {
        TransactionTemplate tx = newDispatchTransactionTemplate();
        LocalDateTime now = LocalDateTime.now();
        return tx.execute(status -> outboxRepository.findByIdForUpdate(outboxId)
                .filter(outbox -> outbox.isDispatchable(now))
                .map(outbox -> {
                    outbox.markDispatching();
                    outboxRepository.save(outbox);
                    return DispatchCommand.from(outbox);
                })
                .orElse(null));
    }

    private void markDispatched(UUID outboxId) {
        TransactionTemplate tx = newDispatchTransactionTemplate();
        tx.executeWithoutResult(status -> outboxRepository.findById(outboxId).ifPresent(outbox -> {
            outbox.markDispatched();
            outboxRepository.save(outbox);
        }));
    }

    private void markFailed(UUID outboxId, RuntimeException exception) {
        TransactionTemplate tx = newDispatchTransactionTemplate();
        tx.executeWithoutResult(status -> outboxRepository.findById(outboxId).ifPresent(outbox -> {
            if (outbox.getAttemptCount() >= maxAttempts) {
                outbox.markDeadLettered(rootMessage(exception));
                outboxRepository.save(outbox);
                log.error("Temporal outbox dispatch dead-lettered: outbox_id={} signal_type={} project_id={} attempts={}",
                        outbox.getOutboxId(), outbox.getSignalType(), outbox.getProjectId(), outbox.getAttemptCount());
                return;
            }
            long delaySeconds = Math.min(300L, 5L * (1L << Math.min(outbox.getAttemptCount(), 5)));
            outbox.markFailed(rootMessage(exception), LocalDateTime.now().plusSeconds(delaySeconds));
            outboxRepository.save(outbox);
        }));
    }

    private void markDeadLettered(UUID outboxId, String reason) {
        TransactionTemplate tx = newDispatchTransactionTemplate();
        tx.executeWithoutResult(status -> outboxRepository.findById(outboxId).ifPresent(outbox -> {
            outbox.markDeadLettered(reason);
            outboxRepository.save(outbox);
        }));
    }

    private boolean dispatch(DispatchCommand command) {
        switch (command.signalType()) {
            case START_PROJECT -> {
                if (!isStartProjectDispatchAllowed(command)) {
                    return false;
                }
                ProjectWorkflowStartResult result = temporalWorkflowGateway.startProjectWorkflow(
                        objectMapper.convertValue(command.payload(), ProjectWorkflowStartRequest.class));
                markWorkflowStarted(command.projectId(), result);
                return true;
            }
            case SUBMIT_BENCHMARK -> {
                temporalWorkflowGateway.submitBenchmark(
                        objectMapper.convertValue(command.payload(), ProjectWorkflowSubmitBenchmarkSignal.class));
                return true;
            }
            case SUBMIT_INTAKE -> {
                temporalWorkflowGateway.submitIntake(
                        objectMapper.convertValue(command.payload(), ProjectWorkflowSubmitIntakeSignal.class));
                return true;
            }
            case SUBMIT_PLANNING_MESSAGE -> {
                temporalWorkflowGateway.submitPlanningMessage(
                        objectMapper.convertValue(command.payload(), ProjectWorkflowSubmitPlanningMessageSignal.class));
                return true;
            }
            case APPROVE_BRIEF -> {
                temporalWorkflowGateway.approveBrief(
                        objectMapper.convertValue(command.payload(), ProjectWorkflowApproveBriefSignal.class));
                return true;
            }
            case REQUEST_BRIEF_REVISION -> {
                temporalWorkflowGateway.requestBriefRevision(
                        objectMapper.convertValue(command.payload(), ProjectWorkflowRequestBriefRevisionSignal.class));
                return true;
            }
            case REQUEST_GENERATION -> {
                temporalWorkflowGateway.requestGeneration(
                        objectMapper.convertValue(command.payload(), ProjectWorkflowCreateGenerationSignal.class));
                return true;
            }
        }
        throw new IllegalStateException("Unsupported workflow outbox signal type: " + command.signalType());
    }

    private boolean isStartProjectDispatchAllowed(DispatchCommand command) {
        return projectRepository.findById(command.projectId())
                .map(project -> {
                    if (project.getStatus() == ProjectStatus.CREATED) {
                        return true;
                    }
                    String reason = "start skipped because project status is " + project.getStatus();
                    markDeadLettered(command.outboxId(), reason);
                    log.warn("Temporal project workflow start skipped: outbox_id={} project_id={} status={}",
                            command.outboxId(), command.projectId(), project.getStatus());
                    return false;
                })
                .orElseGet(() -> {
                    markDeadLettered(command.outboxId(), "start skipped because project was not found");
                    log.warn("Temporal project workflow start skipped because project was not found: outbox_id={} project_id={}",
                            command.outboxId(), command.projectId());
                    return false;
                });
    }

    private void markWorkflowStarted(UUID projectId, ProjectWorkflowStartResult result) {
        if (result == null || !result.started()) {
            return;
        }
        TransactionTemplate tx = newDispatchTransactionTemplate();
        tx.executeWithoutResult(status -> projectRepository.findById(projectId).ifPresent(project -> {
            project.updateWorkflowBindingPreservingRunId(result.workflowId(), result.runId());
            projectRepository.save(project);
        }));
    }

    private TransactionTemplate newDispatchTransactionTemplate() {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        // afterCommit callbacks run before Spring fully clears the committing transaction resources.
        // A fresh transaction is required before executing pessimistic locks or status writes.
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return tx;
    }

    private String buildDedupeKey(ProjectWorkflowOutboxSignalType signalType, UUID projectId, Map<String, Object> payload) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            String canonicalPayload = objectMapper.writer()
                    .with(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                    .writeValueAsString(payload);
            byte[] hash = digest.digest(canonicalPayload.getBytes(StandardCharsets.UTF_8));
            return signalType.name() + ":" + projectId + ":" + HexFormat.of().formatHex(hash).substring(0, 32);
        } catch (Exception exception) {
            throw new IllegalStateException("failed to build workflow outbox dedupe key", exception);
        }
    }

    private String rootMessage(Throwable error) {
        Throwable current = error;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        String message = current.getMessage();
        return message != null && message.length() > 1000 ? message.substring(0, 1000) : message;
    }

    private record DispatchCommand(
            UUID outboxId,
            UUID projectId,
            ProjectWorkflowOutboxSignalType signalType,
            Map<String, Object> payload
    ) {
        static DispatchCommand from(ProjectWorkflowOutbox outbox) {
            return new DispatchCommand(
                    outbox.getOutboxId(),
                    outbox.getProjectId(),
                    outbox.getSignalType(),
                    outbox.getPayload());
        }
    }
}
