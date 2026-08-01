package com.java.bukae.project.workflow;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.project.dto.internal.request.ProjectFailureRecordRequest;
import com.java.bukae.project.entity.ProjectWorkflowOutbox;
import com.java.bukae.project.entity.ProjectWorkflowOutboxSignalType;
import com.java.bukae.project.entity.ProjectWorkflowOutboxStatus;
import com.java.bukae.project.entity.ProjectStatus;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ProjectWorkflowOutboxRepository;
import com.java.bukae.project.runtime.ProjectRuntimeInternalService;
import com.java.bukae.project.workflow.dto.ProjectWorkflowApproveBriefSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowCreateGenerationSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowPrepareReferenceTemplateSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowRequestBriefRevisionSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowStartRequest;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitBenchmarkSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitIntakeSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitPlanningMessageSignal;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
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
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
    private final ProjectRuntimeInternalService projectRuntimeInternalService;
    private final ObjectMapper objectMapper;
    private final PlatformTransactionManager transactionManager;
    private final AccountLifecycleFence lifecycleFence;
    @Autowired(required = false)
    private ApplicationEventPublisher eventPublisher;

    private static final List<String> VOLATILE_DEDUPE_KEYS = List.of(
            "attemptId",
            "planningAttemptId",
            "__retryAttemptId",
            "traceId",
            "requestId",
            "approvedByUserId",
            "occurredAt",
            "receivedAt",
            "timestamp"
    );

    @Value("${app.temporal.outbox.enabled:true}")
    private boolean enabled;

    @Value("${app.temporal.outbox.dispatch-lease-timeout-seconds:120}")
    private long dispatchLeaseTimeoutSeconds;

    @Value("${app.temporal.outbox.max-attempts:10}")
    private int maxAttempts;

    public UUID enqueue(ProjectWorkflowStartRequest request) {
        return enqueue(ProjectWorkflowOutboxSignalType.START_PROJECT, request.projectId(), "start_project", request);
    }

    public UUID enqueue(ProjectWorkflowSubmitBenchmarkSignal signal) {
        return enqueue(ProjectWorkflowOutboxSignalType.SUBMIT_BENCHMARK, signal.projectId(), "submit_benchmark", signal);
    }

    public UUID enqueue(ProjectWorkflowSubmitIntakeSignal signal) {
        String commandType = "planning_retry".equals(signal.normalizedPayload().get("__retryReason"))
                ? "planning_retry"
                : "submit_intake";
        return enqueue(ProjectWorkflowOutboxSignalType.SUBMIT_INTAKE, signal.projectId(), commandType, signal);
    }

    public UUID enqueue(ProjectWorkflowSubmitPlanningMessageSignal signal) {
        String commandType = "refresh_request".equals(signal.messageType())
                ? "planning_refresh"
                : "planning_message";
        return enqueue(ProjectWorkflowOutboxSignalType.SUBMIT_PLANNING_MESSAGE, signal.projectId(), commandType, signal);
    }

    public UUID enqueue(ProjectWorkflowApproveBriefSignal signal) {
        return enqueue(ProjectWorkflowOutboxSignalType.APPROVE_BRIEF, signal.projectId(), "approve_brief", signal);
    }

    public UUID enqueue(ProjectWorkflowRequestBriefRevisionSignal signal) {
        return enqueue(ProjectWorkflowOutboxSignalType.REQUEST_BRIEF_REVISION, signal.projectId(), "request_brief_revision", signal);
    }

    public UUID enqueue(ProjectWorkflowPrepareReferenceTemplateSignal signal) {
        return enqueue(
                ProjectWorkflowOutboxSignalType.REQUEST_REFERENCE_TEMPLATE_PREPARATION,
                signal.projectId(),
                "request_reference_template_preparation",
                signal
        );
    }

    public UUID enqueue(ProjectWorkflowCreateGenerationSignal signal) {
        return enqueue(ProjectWorkflowOutboxSignalType.REQUEST_GENERATION, signal.projectId(), "request_generation", signal);
    }

    public UUID enqueue(ProjectWorkflowCreateGenerationSignal signal, String idempotencyKey) {
        Map<String, Object> payload = objectMapper.convertValue(signal, MAP_TYPE);
        return enqueue(new ProjectWorkflowCommandEnvelope(
                ProjectWorkflowOutboxSignalType.REQUEST_GENERATION,
                signal.projectId(),
                "request_generation",
                idempotencyKey,
                payload,
                stableDedupePayload(payload)
        ));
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
            tx.executeWithoutResult(status -> lockFencedOutbox(staleItem.getOutboxId())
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

    public UUID enqueue(ProjectWorkflowCommandEnvelope envelope) {
        lockActiveOwner(envelope.projectId());
        String dedupeKey = buildDedupeKey(
                envelope.signalType(),
                envelope.projectId(),
                envelope.commandType(),
                envelope.commandIdempotencyKey(),
                envelope.dedupePayload()
        );

        Optional<ProjectWorkflowOutbox> existing = outboxRepository.findByDedupeKey(dedupeKey);
        if (existing.isPresent()) {
            log.info("Temporal outbox duplicate command suppressed: outbox_id={} signal_type={} project_id={} command_type={}",
                    existing.get().getOutboxId(), envelope.signalType(), envelope.projectId(), envelope.commandType());
            return existing.get().getOutboxId();
        }

        ProjectWorkflowOutbox outbox = ProjectWorkflowOutbox.pending(
                envelope.projectId(),
                envelope.signalType(),
                dedupeKey,
                envelope.signalPayload()
        );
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

    private UUID enqueue(
            ProjectWorkflowOutboxSignalType signalType,
            UUID projectId,
            String commandType,
            Object signal
    ) {
        Map<String, Object> payload = objectMapper.convertValue(signal, MAP_TYPE);
        return enqueue(new ProjectWorkflowCommandEnvelope(
                signalType,
                projectId,
                commandType,
                null,
                payload,
                stableDedupePayload(payload)
        ));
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
        return tx.execute(status -> lockFencedOutbox(outboxId)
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
        tx.executeWithoutResult(status -> lockFencedOutbox(outboxId)
                .filter(outbox -> outbox.getStatus() == ProjectWorkflowOutboxStatus.DISPATCHING)
                .ifPresent(outbox -> {
            outbox.markDispatched();
            outboxRepository.save(outbox);
        }));
    }

    private void markFailed(UUID outboxId, RuntimeException exception) {
        TransactionTemplate tx = newDispatchTransactionTemplate();
        DeadLetterFailure deadLetterFailure = tx.execute(status -> lockFencedOutbox(outboxId)
                .filter(outbox -> outbox.getStatus() == ProjectWorkflowOutboxStatus.DISPATCHING)
                .map(outbox -> {
            if (outbox.getAttemptCount() >= maxAttempts) {
                String failureMessage = rootMessage(exception);
                outbox.markDeadLettered(failureMessage);
                outboxRepository.save(outbox);
                log.error("Temporal outbox dispatch dead-lettered: outbox_id={} signal_type={} project_id={} attempts={}",
                        outbox.getOutboxId(), outbox.getSignalType(), outbox.getProjectId(), outbox.getAttemptCount());
                return DeadLetterFailure.from(outbox, failureMessage);
            }
            long delaySeconds = Math.min(300L, 5L * (1L << Math.min(outbox.getAttemptCount(), 5)));
            outbox.markFailed(rootMessage(exception), LocalDateTime.now().plusSeconds(delaySeconds));
            outboxRepository.save(outbox);
            return null;
        }).orElse(null));
        if (deadLetterFailure != null) {
            recordDeadLetterFailure(deadLetterFailure);
        }
    }

    private void recordDeadLetterFailure(DeadLetterFailure failure) {
        if (failure.signalType() == ProjectWorkflowOutboxSignalType.APPROVE_BRIEF) {
            log.error("Temporal approveBrief outbox dead-lettered without stale-safe failure fence: outbox_id={} project_id={}",
                    failure.outboxId(), failure.projectId());
            return;
        }
        try {
            projectRuntimeInternalService.recordProjectFailure(
                    failure.projectId(),
                    new ProjectFailureRecordRequest(
                        failure.signalType().name(),
                        "dispatch_workflow_signal",
                        failureStageFromSignal(failure.signalType()),
                        "workflow_dispatch_dead_lettered",
                        "워크플로 신호 전달이 반복 실패했습니다.",
                        true,
                        "잠시 후 다시 시도해 주세요. 반복되면 Temporal/API 연결 상태를 점검해야 합니다.",
                        sourceFromSignal(failure.signalType()),
                        LocalDateTime.now().toString(),
                        "workflow_dispatch_dead_lettered",
                        failure.failureMessage(),
                        planningSessionId(failure),
                        attemptId(failure),
                        generationRequestId(failure)
                    )
            );
        } catch (RuntimeException exception) {
            log.error("Temporal outbox dead-letter failure surfacing failed: outbox_id={} signal_type={} project_id={}",
                    failure.outboxId(), failure.signalType(), failure.projectId(), exception);
        }
    }

    private String sourceFromSignal(ProjectWorkflowOutboxSignalType signalType) {
        return switch (signalType) {
            case SUBMIT_BENCHMARK -> "benchmark";
            case SUBMIT_INTAKE, SUBMIT_PLANNING_MESSAGE, REQUEST_BRIEF_REVISION, REQUEST_REFERENCE_TEMPLATE_PREPARATION -> "planning";
            case REQUEST_GENERATION -> "generation";
            case START_PROJECT, APPROVE_BRIEF -> "project";
        };
    }

    private String failureStageFromSignal(ProjectWorkflowOutboxSignalType signalType) {
        return switch (signalType) {
            case SUBMIT_BENCHMARK -> "BENCHMARK_ANALYSIS";
            case SUBMIT_INTAKE, SUBMIT_PLANNING_MESSAGE, REQUEST_BRIEF_REVISION, REQUEST_REFERENCE_TEMPLATE_PREPARATION -> "PLANNING";
            case REQUEST_GENERATION -> "GENERATION";
            case START_PROJECT, APPROVE_BRIEF -> "PROJECT_CREATED";
        };
    }

    private UUID generationRequestId(DeadLetterFailure failure) {
        return payloadUuid(failure, "generationRequestId", "generation_request_id");
    }

    private UUID planningSessionId(DeadLetterFailure failure) {
        return payloadUuid(failure, "planningSessionId", "planning_session_id");
    }

    private UUID attemptId(DeadLetterFailure failure) {
        return payloadUuid(failure, "attemptId", "planningAttemptId", "__retryAttemptId");
    }

    private UUID payloadUuid(DeadLetterFailure failure, String... keys) {
        if (failure.payload() == null) {
            return null;
        }
        UUID value = parseUuidFromMap(failure.payload(), keys);
        if (value != null) {
            return value;
        }
        Object normalizedPayload = failure.payload().get("normalizedPayload");
        if (normalizedPayload instanceof Map<?, ?> nestedPayload) {
            value = parseUuidFromMap(nestedPayload, keys);
            if (value != null) {
                return value;
            }
        }
        Object nestedPayload = failure.payload().get("payload");
        if (nestedPayload instanceof Map<?, ?> nestedMap) {
            return parseUuidFromMap(nestedMap, keys);
        }
        return null;
    }

    private UUID parseUuidFromMap(Map<?, ?> payload, String... keys) {
        for (String key : keys) {
            UUID value = parseUuid(payload.get(key));
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private UUID parseUuid(Object rawValue) {
        if (rawValue == null) {
            return null;
        }
        try {
            return UUID.fromString(rawValue.toString());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private record DeadLetterFailure(
            UUID outboxId,
            UUID projectId,
            ProjectWorkflowOutboxSignalType signalType,
            Map<String, Object> payload,
            String failureMessage
    ) {
        private static DeadLetterFailure from(ProjectWorkflowOutbox outbox, String failureMessage) {
            return new DeadLetterFailure(
                    outbox.getOutboxId(),
                    outbox.getProjectId(),
                    outbox.getSignalType(),
                    outbox.getPayload(),
                    failureMessage
            );
        }
    }

    private void markDeadLettered(UUID outboxId, String reason) {
        TransactionTemplate tx = newDispatchTransactionTemplate();
        tx.executeWithoutResult(status -> lockFencedOutbox(outboxId)
                .filter(outbox -> outbox.getStatus() != ProjectWorkflowOutboxStatus.DISPATCHED
                        && outbox.getStatus() != ProjectWorkflowOutboxStatus.DEAD_LETTERED)
                .ifPresent(outbox -> {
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
            case REQUEST_REFERENCE_TEMPLATE_PREPARATION -> {
                temporalWorkflowGateway.requestReferenceTemplatePreparation(
                        objectMapper.convertValue(command.payload(), ProjectWorkflowPrepareReferenceTemplateSignal.class));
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
        tx.executeWithoutResult(status -> {
            lockActiveOwner(projectId);
            projectRepository.findById(projectId).ifPresent(project -> {
            project.updateWorkflowBindingPreservingRunId(result.workflowId(), result.runId());
            projectRepository.save(project);
            });
        });
        if (result.runId() != null && !result.runId().isBlank()) {
            if (eventPublisher != null) {
                try {
                    eventPublisher.publishEvent(new ProjectWorkflowStartedEvent(projectId, result.workflowId(), result.runId()));
                } catch (RuntimeException eventFailure) {
                    log.error("Reference guide coordinator event deferred: project_id={} workflow_id={}",
                            projectId, result.workflowId(), eventFailure);
                }
            }
        }
    }

    private void lockActiveOwner(UUID projectId) {
        UUID userId = projectRepository.findUserIdByProjectId(projectId)
                .orElseThrow(() -> new com.java.bukae.exception.BusinessException(
                        com.java.bukae.exception.ErrorCode.NOT_FOUND, "프로젝트 소유자를 찾을 수 없습니다."));
        lifecycleFence.lockActive(userId);
    }

    private Optional<ProjectWorkflowOutbox> lockFencedOutbox(UUID outboxId) {
        ProjectWorkflowOutbox peek = outboxRepository.findById(outboxId).orElse(null);
        if (peek == null) {
            return Optional.empty();
        }
        UUID ownerId = projectRepository.findUserIdByProjectId(peek.getProjectId()).orElse(null);
        if (ownerId == null) {
            return deadLetterWithoutOwner(outboxId, "owner_inactive");
        }
        try {
            lifecycleFence.lockActive(ownerId);
        } catch (BusinessException inactive) {
            return deadLetterWithoutOwner(outboxId, "owner_inactive");
        }
        return outboxRepository.findByIdForUpdate(outboxId)
                .filter(outbox -> Objects.equals(outbox.getProjectId(), peek.getProjectId()))
                .filter(outbox -> projectRepository.findUserIdByProjectId(outbox.getProjectId())
                        .map(ownerId::equals).orElse(false));
    }

    private Optional<ProjectWorkflowOutbox> deadLetterWithoutOwner(UUID outboxId, String reason) {
        return outboxRepository.findByIdForUpdate(outboxId).map(outbox -> {
            if (outbox.getStatus() != ProjectWorkflowOutboxStatus.DISPATCHED
                    && outbox.getStatus() != ProjectWorkflowOutboxStatus.DEAD_LETTERED) {
                outbox.markDeadLettered(reason);
                outboxRepository.save(outbox);
            }
            return outbox;
        });
    }

    private TransactionTemplate newDispatchTransactionTemplate() {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        // afterCommit callbacks run before Spring fully clears the committing transaction resources.
        // A fresh transaction is required before executing pessimistic locks or status writes.
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return tx;
    }

    private Map<String, Object> stableDedupePayload(Map<String, Object> payload) {
        return sanitizeDedupeMap(payload);
    }

    private Map<String, Object> sanitizeDedupeMap(Map<?, ?> payload) {
        if (payload == null || payload.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> sanitized = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : payload.entrySet()) {
            String key = String.valueOf(entry.getKey());
            if (isVolatileDedupeKey(key)) {
                continue;
            }
            sanitized.put(key, sanitizeDedupeValue(entry.getValue()));
        }
        return Collections.unmodifiableMap(sanitized);
    }

    private Object sanitizeDedupeValue(Object value) {
        if (value instanceof Map<?, ?> nestedMap) {
            return sanitizeDedupeMap(nestedMap);
        }
        if (value instanceof List<?> nestedList) {
            return nestedList.stream()
                    .map(this::sanitizeDedupeValue)
                    .toList();
        }
        return value;
    }

    private boolean isVolatileDedupeKey(String key) {
        return VOLATILE_DEDUPE_KEYS.stream().anyMatch(volatileKey -> volatileKey.equalsIgnoreCase(key));
    }

    private String buildDedupeKey(
            ProjectWorkflowOutboxSignalType signalType,
            UUID projectId,
            String commandType,
            String commandIdempotencyKey,
            Map<String, Object> dedupePayload
    ) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            Map<String, Object> canonicalCommand = new LinkedHashMap<>();
            canonicalCommand.put("commandType", commandType);
            if (commandIdempotencyKey != null && !commandIdempotencyKey.isBlank()) {
                canonicalCommand.put("commandIdempotencyKey", commandIdempotencyKey.trim());
            }
            canonicalCommand.put("payload", dedupePayload);
            String canonicalPayload = objectMapper.writer()
                    .with(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                    .writeValueAsString(canonicalCommand);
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
