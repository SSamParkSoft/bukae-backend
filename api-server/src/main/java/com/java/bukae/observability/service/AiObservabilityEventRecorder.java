package com.java.bukae.observability.service;

import com.java.bukae.observability.dto.AiObservabilityEventIngestRequest;
import com.java.bukae.observability.entity.AiObservabilityEvent;
import com.java.bukae.observability.repository.AiObservabilityEventRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
public class AiObservabilityEventRecorder {

    private final AiObservabilityEventRepository aiObservabilityEventRepository;
    private final TelemetryPayloadSanitizer payloadSanitizer;
    private final TelemetryOwnerGuard ownerGuard;
    private final TransactionTemplate transactionTemplate;

    public AiObservabilityEventRecorder(
            AiObservabilityEventRepository aiObservabilityEventRepository,
            TelemetryPayloadSanitizer payloadSanitizer,
            TelemetryOwnerGuard ownerGuard,
            PlatformTransactionManager transactionManager
    ) {
        this.aiObservabilityEventRepository = aiObservabilityEventRepository;
        this.payloadSanitizer = payloadSanitizer;
        this.ownerGuard = ownerGuard;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public boolean record(AiObservabilityEventIngestRequest request) {
        String idempotencyKey = StringUtils.hasText(request.idempotencyKey())
                ? request.idempotencyKey().trim()
                : UUID.randomUUID().toString();

        try {
            return Boolean.TRUE.equals(transactionTemplate.execute(status -> {
                ownerGuard.verifyAi(request.userId(), request.projectId(), request.workflowId(),
                        request.workflowRunId(), request.artifactStorageKey());
                if (aiObservabilityEventRepository.existsByIdempotencyKey(idempotencyKey)) {
                    log.info("중복 AI observability event 무시: idempotency_key={}", idempotencyKey);
                    return false;
                }
                aiObservabilityEventRepository.saveAndFlush(AiObservabilityEvent.create(
                        idempotencyKey,
                        defaultIfBlank(request.eventName(), "llm:call_complete"),
                        request.projectId(),
                        request.userId(),
                        request.workflowId(),
                        request.workflowRunId(),
                        request.activityName(),
                        request.activityAttempt(),
                        request.stage(),
                        request.promptName(),
                        request.promptVersion(),
                        request.modelName(),
                        request.modelRoute(),
                        request.inputTokens(),
                        request.outputTokens(),
                        request.cachedTokens(),
                        request.thoughtsTokens(),
                        request.totalTokens(),
                        request.billableInputTokens(),
                        request.billableOutputTokens(),
                        request.estimatedCostUsd(),
                        request.latencyMs(),
                        request.finishReason(),
                        request.validationStatus(),
                        request.failureCategory(),
                        request.failureReason(),
                        request.artifactType(),
                        request.artifactStorageKey(),
                        request.artifactChecksum(),
                        payloadSanitizer.sanitize(request.payloadSummary() == null ? Map.of() : request.payloadSummary())
                ));
                return true;
            }));
        } catch (DataIntegrityViolationException exception) {
            if (aiObservabilityEventRepository.existsByIdempotencyKey(idempotencyKey)) {
                log.info("동시 수신된 중복 AI observability event 무시: idempotency_key={}", idempotencyKey);
                return false;
            }
            throw exception;
        }
    }

    private String defaultIfBlank(String value, String fallback) {
        return StringUtils.hasText(value) ? value.trim() : fallback;
    }
}
