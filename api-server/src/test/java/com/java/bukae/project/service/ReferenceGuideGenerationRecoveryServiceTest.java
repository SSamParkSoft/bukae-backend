package com.java.bukae.project.service;

import com.java.bukae.project.entity.ReferenceGuideGenerationOperation;
import com.java.bukae.project.entity.ReferenceGuideGenerationOperationStatus;
import com.java.bukae.project.repository.ReferenceGuideGenerationOperationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class ReferenceGuideGenerationRecoveryServiceTest {

    @Test
    void recoverStartedOperations_shouldMarkOnlyBoundedFailureAsStartRecoveryRequired() {
        ReferenceGuideGenerationOperationRepository operationRepository = mock(ReferenceGuideGenerationOperationRepository.class);
        ReferenceGuideGenerationService generationService = mock(ReferenceGuideGenerationService.class);
        PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
        TransactionStatus transactionStatus = mock(TransactionStatus.class);
        UUID operationId = UUID.randomUUID();
        ReferenceGuideGenerationOperation operation = ReferenceGuideGenerationOperation.admissionPending(
                UUID.randomUUID(), UUID.randomUUID(), "key", "hash", ReferenceGuideGenerationService.OUTPUT_PROFILE,
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        operation.markWorkflowStarted("run-1", java.time.LocalDateTime.now());

        given(transactionManager.getTransaction(any(TransactionDefinition.class))).willReturn(transactionStatus);
        given(operationRepository.findRecoverableOperationIds(20)).willReturn(List.of(operationId));
        doThrow(new IllegalStateException("credit fence unavailable"))
                .when(generationService).enqueueRequestGenerationAfterStart(operationId);
        given(operationRepository.findForUpdate(operationId)).willReturn(Optional.of(operation));
        given(operationRepository.findGenerationTerminalStatusRows(20)).willReturn(List.of());

        new ReferenceGuideGenerationRecoveryService(
                operationRepository, generationService, transactionManager)
                .recoverStartedOperations();

        assertThat(operation.getStatus()).isEqualTo(ReferenceGuideGenerationOperationStatus.START_RECOVERY_REQUIRED);
        verify(operationRepository).save(operation);
    }

    @Test
    void recoverStartedOperations_shouldBatchTerminalStatusesWithoutLoadingGenerationEntities() {
        ReferenceGuideGenerationOperationRepository operationRepository = mock(ReferenceGuideGenerationOperationRepository.class);
        ReferenceGuideGenerationService generationService = mock(ReferenceGuideGenerationService.class);
        PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
        TransactionStatus transactionStatus = mock(TransactionStatus.class);
        UUID completedOperationId = UUID.randomUUID();
        UUID failedOperationId = UUID.randomUUID();
        ReferenceGuideGenerationOperationRepository.GenerationTerminalStatusRow completed = mock();
        ReferenceGuideGenerationOperationRepository.GenerationTerminalStatusRow failed = mock();

        given(completed.getOperationId()).willReturn(completedOperationId);
        given(completed.getGenerationStatus()).willReturn("COMPLETED");
        given(failed.getOperationId()).willReturn(failedOperationId);
        given(failed.getGenerationStatus()).willReturn("FAILED");
        given(transactionManager.getTransaction(any(TransactionDefinition.class))).willReturn(transactionStatus);
        given(operationRepository.findRecoverableOperationIds(20)).willReturn(List.of());
        given(operationRepository.findGenerationTerminalStatusRows(20)).willReturn(List.of(completed, failed));

        new ReferenceGuideGenerationRecoveryService(
                operationRepository, generationService, transactionManager)
                .recoverStartedOperations();

        verify(operationRepository).markTerminalByOperationIds(
                List.of(completedOperationId),
                ReferenceGuideGenerationOperationStatus.GENERATION_ENQUEUED,
                ReferenceGuideGenerationOperationStatus.COMPLETED
        );
        verify(operationRepository).markTerminalByOperationIds(
                List.of(failedOperationId),
                ReferenceGuideGenerationOperationStatus.GENERATION_ENQUEUED,
                ReferenceGuideGenerationOperationStatus.FAILED
        );
    }
}
