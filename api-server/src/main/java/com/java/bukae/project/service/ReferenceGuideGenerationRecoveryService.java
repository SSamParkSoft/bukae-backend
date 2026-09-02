package com.java.bukae.project.service;

import com.java.bukae.project.entity.ReferenceGuideGenerationOperation;
import com.java.bukae.project.entity.ReferenceGuideGenerationOperationStatus;
import com.java.bukae.project.repository.ReferenceGuideGenerationOperationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class ReferenceGuideGenerationRecoveryService {

    private static final int RECOVERY_BATCH_SIZE = 20;

    private final ReferenceGuideGenerationOperationRepository operationRepository;
    private final ReferenceGuideGenerationService generationService;
    private final PlatformTransactionManager transactionManager;

    @Scheduled(fixedDelayString = "${app.reference-guide-generation.recovery-interval-ms:10000}")
    public void recoverStartedOperations() {
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        transaction.executeWithoutResult(status -> {
            List<UUID> ids = operationRepository.findRecoverableOperationIds(RECOVERY_BATCH_SIZE);
            for (UUID operationId : ids) {
                try {
                    generationService.enqueueRequestGenerationAfterStart(operationId);
                } catch (RuntimeException exception) {
                    operationRepository.findForUpdate(operationId).ifPresent(operation -> {
                        if (operation.getStatus() == ReferenceGuideGenerationOperationStatus.WORKFLOW_STARTED) {
                            operation.markStartRecoveryRequired();
                            operationRepository.save(operation);
                        }
                    });
                    log.error("Reference guide start recovery required: operation_id={}", operationId, exception);
                }
            }
            Map<ReferenceGuideGenerationOperationStatus, List<UUID>> terminalOperationIds = new EnumMap<>(
                    ReferenceGuideGenerationOperationStatus.class);
            operationRepository.findGenerationTerminalStatusRows(RECOVERY_BATCH_SIZE).forEach(row -> {
                ReferenceGuideGenerationOperationStatus terminalStatus = terminalStatus(row.getGenerationStatus());
                if (terminalStatus != null) {
                    terminalOperationIds.computeIfAbsent(terminalStatus, ignored -> new java.util.ArrayList<>())
                            .add(row.getOperationId());
                }
            });
            terminalOperationIds.forEach((terminalStatus, operationIds) -> {
                if (terminalStatus != null && !operationIds.isEmpty()) {
                    operationRepository.markTerminalByOperationIds(
                            operationIds,
                            ReferenceGuideGenerationOperationStatus.GENERATION_ENQUEUED,
                            terminalStatus
                    );
                }
            });
        });
    }

    private ReferenceGuideGenerationOperationStatus terminalStatus(String generationStatus) {
        if (generationStatus == null) return null;
        return switch (generationStatus) {
            case "COMPLETED" -> ReferenceGuideGenerationOperationStatus.COMPLETED;
            case "FAILED" -> ReferenceGuideGenerationOperationStatus.FAILED;
            case "CANCELLED" -> ReferenceGuideGenerationOperationStatus.CANCELLED;
            default -> null;
        };
    }
}
