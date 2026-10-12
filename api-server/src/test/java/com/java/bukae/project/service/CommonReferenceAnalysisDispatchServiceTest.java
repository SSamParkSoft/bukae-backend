package com.java.bukae.project.service;

import com.java.bukae.project.repository.CommonReferenceAnalysisDispatchRepository;
import com.java.bukae.project.repository.CommonReferenceAnalysisRepository;
import com.java.bukae.project.workflow.common.CommonReferenceAnalysisTemporalGateway;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.plan.PlanAccessService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.*;

class CommonReferenceAnalysisDispatchServiceTest {
    private final CommonReferenceAnalysisDispatchRepository repository = mock(CommonReferenceAnalysisDispatchRepository.class);
    private final CommonReferenceAnalysisRepository analysisRepository = mock(CommonReferenceAnalysisRepository.class);
    private final CommonReferenceAnalysisTemporalGateway gateway = mock(CommonReferenceAnalysisTemporalGateway.class);
    private final PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
    private final AccountLifecycleFence accountLifecycleFence = mock(AccountLifecycleFence.class);
    private final PlanAccessService planAccessService = mock(PlanAccessService.class);
    private final java.util.List<Runnable> queuedTasks = new java.util.ArrayList<>();
    private final java.util.concurrent.Executor dispatchExecutor = mock(java.util.concurrent.Executor.class);
    private final CommonReferenceAnalysisDispatchService service =
            new CommonReferenceAnalysisDispatchService(repository, analysisRepository, gateway, transactionManager,
                    accountLifecycleFence, planAccessService, dispatchExecutor, new com.java.bukae.project.persistence.DbWriteGate(16, 0), org.mockito.Mockito.mock(com.java.bukae.project.persistence.PersistenceTimeBudget.class));

    @Test
    void confirmedTemporalStartWithDbAcknowledgementFailureDoesNotDeadLetterTenthAttempt() {
        ReflectionTestUtils.setField(service, "enabled", true);
        ReflectionTestUtils.setField(service, "referenceIdeationEnabled", true);
        UUID analysisId = UUID.randomUUID();
        UUID dispatchId = UUID.randomUUID();
        var dispatch = com.java.bukae.project.entity.CommonReferenceAnalysisDispatch.pending(
                analysisId, UUID.randomUUID(), "key", "hash", "workflow", ideationInput());
        ReflectionTestUtils.setField(dispatch, "dispatchId", dispatchId);
        ReflectionTestUtils.setField(dispatch, "attemptCount", 9);
        var analysis = com.java.bukae.project.entity.CommonReferenceAnalysis.createReferenceIdeation(
                dispatch.getUserId(), java.util.List.of(UUID.randomUUID(), UUID.randomUUID()), "key");
        ReflectionTestUtils.setField(analysis, "commonAnalysisId", analysisId);
        when(repository.findById(dispatchId)).thenReturn(java.util.Optional.of(dispatch));
        when(repository.findByIdForUpdate(dispatchId)).thenReturn(java.util.Optional.of(dispatch));
        when(analysisRepository.findByCommonAnalysisIdAndUserIdForUpdate(analysisId, dispatch.getUserId()))
                .thenReturn(java.util.Optional.of(analysis));
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus())
                .thenThrow(new org.springframework.dao.QueryTimeoutException("acknowledgement DB timeout"))
                .thenReturn(new SimpleTransactionStatus());
        when(gateway.startWorkflow(any(), eq("workflow"))).thenReturn(
                com.java.bukae.project.workflow.ProjectWorkflowStartResult.started("workflow", "run-confirmed"));

        assertThatCode(() -> service.dispatchById(dispatchId)).doesNotThrowAnyException();

        assertThat(dispatch.getStatus()).isEqualTo(com.java.bukae.project.entity.CommonReferenceAnalysisDispatchStatus.DISPATCHING);
        assertThat(dispatch.getAttemptCount()).isEqualTo(10);
        assertThat(analysis.getStatus()).isEqualTo(com.java.bukae.project.entity.CommonReferenceAnalysisStatus.QUEUED);
        verify(planAccessService, never()).fail(any(), any());
        verify(transactionManager, times(2)).getTransaction(any());
    }

    @Test
    void defaultClosedFencePreventsSchedulerClaimAndAdmission() {
        ReflectionTestUtils.setField(service, "enabled", true);
        ReflectionTestUtils.setField(service, "referenceIdeationEnabled", false);

        service.dispatchDue();
        assertThatThrownBy(() -> service.createPending(null, UUID.randomUUID(), "key", "hash", java.util.Map.of()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("common reference dispatch is fenced");
        verifyNoInteractions(repository, gateway, transactionManager);
    }

    @Test
    void openFenceClaimsInsideRequiresNewTransactionBeforeStartingWorkflow() {
        ReflectionTestUtils.setField(service, "enabled", true);
        ReflectionTestUtils.setField(service, "referenceIdeationEnabled", true);
        var analysisId = UUID.randomUUID();
        var dispatch = com.java.bukae.project.entity.CommonReferenceAnalysisDispatch.pending(
                analysisId, UUID.randomUUID(), "key", "hash", "workflow",
                java.util.Map.of("contractVersion", com.java.bukae.project.entity.CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1));
        UUID dispatchId = UUID.randomUUID();
        ReflectionTestUtils.setField(dispatch, "dispatchId", dispatchId);
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        var analysis = com.java.bukae.project.entity.CommonReferenceAnalysis.createReferenceIdeation(
                dispatch.getUserId(), java.util.List.of(UUID.randomUUID(), UUID.randomUUID()), "key");
        ReflectionTestUtils.setField(analysis, "commonAnalysisId", analysisId);
        when(repository.findById(dispatchId)).thenReturn(java.util.Optional.of(dispatch));
        when(repository.findByIdForUpdate(dispatchId)).thenReturn(java.util.Optional.of(dispatch));
        when(analysisRepository.findByCommonAnalysisIdAndUserIdForUpdate(analysisId, dispatch.getUserId()))
                .thenReturn(java.util.Optional.of(analysis));
        when(gateway.startWorkflow(any(), eq("workflow"))).thenReturn(
                com.java.bukae.project.workflow.ProjectWorkflowStartResult.started("workflow", "run"));

        service.dispatchById(dispatchId);

        var definitions = org.mockito.ArgumentCaptor.forClass(TransactionDefinition.class);
        verify(transactionManager, atLeast(2)).getTransaction(definitions.capture());
        org.assertj.core.api.Assertions.assertThat(definitions.getAllValues())
                .allMatch(definition -> definition.getPropagationBehavior() == TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        verify(gateway).startWorkflow(any(), eq("workflow"));
    }

    @Test
    void schedulerFiltersContractLaneBeforeApplyingTopTwentyLimit() {
        ReflectionTestUtils.setField(service, "enabled", true);
        ReflectionTestUtils.setField(service, "referenceIdeationEnabled", true);

        service.dispatchDue();

        verify(repository).findTop20EligibleByStatusInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
                eq(java.util.List.of(com.java.bukae.project.entity.CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1)),
                anyList(), any(), any(org.springframework.data.domain.Pageable.class));
        verify(repository, never()).findTop20ByStatusInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(anyList(), any());
    }

    @Test
    void legacyContractCannotBeDispatchedEvenWhenTemporalIsEnabled() {
        ReflectionTestUtils.setField(service, "enabled", true);
        ReflectionTestUtils.setField(service, "referenceIdeationEnabled", true);
        var legacy = com.java.bukae.project.entity.CommonReferenceAnalysis.create(
                UUID.randomUUID(), java.util.List.of(UUID.randomUUID(), UUID.randomUUID()), null, "legacy");

        assertThatThrownBy(() -> service.createPending(legacy, legacy.getUserId(), "legacy", "hash", java.util.Map.of()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("common reference dispatch is fenced");
        verifyNoInteractions(repository, gateway, transactionManager);
    }

    @Test
    void deadLetteredIdeation_marksAnalysisAndAdmissionFailed() {
        UUID id = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        var analysis = com.java.bukae.project.entity.CommonReferenceAnalysis.createReferenceIdeation(
                userId, java.util.List.of(UUID.randomUUID(), UUID.randomUUID()), "key");
        ReflectionTestUtils.setField(analysis, "commonAnalysisId", id);
        var dispatch = com.java.bukae.project.entity.CommonReferenceAnalysisDispatch.pending(
                id, userId, "key", "hash", "workflow", java.util.Map.of());
        ReflectionTestUtils.setField(dispatch, "dispatchId", UUID.randomUUID());
        for (int attempt = 0; attempt < 10; attempt++) dispatch.markDispatching(java.time.LocalDateTime.now());
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(repository.findById(dispatch.getDispatchId())).thenReturn(java.util.Optional.of(dispatch));
        when(repository.findByIdForUpdate(dispatch.getDispatchId())).thenReturn(java.util.Optional.of(dispatch));
        when(analysisRepository.findByCommonAnalysisIdAndUserIdForUpdate(id, userId)).thenReturn(java.util.Optional.of(analysis));

        ReflectionTestUtils.invokeMethod(service, "markFailed", dispatch.getDispatchId(),
                new RuntimeException("temporal unavailable"));

        assertThat(dispatch.getStatus()).isEqualTo(com.java.bukae.project.entity.CommonReferenceAnalysisDispatchStatus.DEAD_LETTERED);
        assertThat(analysis.getStatus()).isEqualTo(com.java.bukae.project.entity.CommonReferenceAnalysisStatus.FAILED);
        verify(planAccessService).fail(userId, id);
    }

    @Test
    void committedAdmissionOnlyEnqueuesAndWorkerRechecksReadiness() {
        var analysis = pendingAdmission();
        var tx = new org.springframework.transaction.support.TransactionTemplate(new AdmissionTransactionManager());
        tx.executeWithoutResult(status -> {
            service.createPending(analysis, analysis.getUserId(), "key", "hash", ideationInput());
            assertThat(queuedTasks).isEmpty();
        });
        assertThat(queuedTasks).hasSize(1);
        verifyNoInteractions(transactionManager, gateway);
        ReflectionTestUtils.setField(service, "referenceIdeationEnabled", false);

        queuedTasks.removeFirst().run();

        verifyNoInteractions(transactionManager, gateway);
    }

    @Test
    void rolledBackAdmissionDoesNotEnqueue() {
        var analysis = pendingAdmission();
        new org.springframework.transaction.support.TransactionTemplate(new AdmissionTransactionManager())
                .executeWithoutResult(status -> {
                    service.createPending(analysis, analysis.getUserId(), "key", "hash", ideationInput());
                    status.setRollbackOnly();
                });

        assertThat(queuedTasks).isEmpty();
        verify(dispatchExecutor, never()).execute(any());
        verifyNoInteractions(transactionManager, gateway);
    }

    @Test
    void admissionWithoutSynchronizationEnqueuesAndWorkerFailureIsContained() {
        var analysis = pendingAdmission();
        var dispatch = service.createPending(analysis, analysis.getUserId(), "key", "hash", ideationInput());
        assertThat(queuedTasks).hasSize(1);
        verifyNoInteractions(transactionManager, gateway);
        when(repository.findById(dispatch.getDispatchId())).thenReturn(java.util.Optional.of(dispatch));
        when(transactionManager.getTransaction(any())).thenThrow(new IllegalStateException("secret database detail"));

        assertThatCode(() -> queuedTasks.removeFirst().run()).doesNotThrowAnyException();

        assertThat(dispatch.getStatus()).isEqualTo(com.java.bukae.project.entity.CommonReferenceAnalysisDispatchStatus.PENDING);
        verifyNoInteractions(gateway);
    }

    @Test
    void rejectedEnqueueKeepsPendingAndSchedulerRecovers() {
        var analysis = pendingAdmission();
        doThrow(new java.util.concurrent.RejectedExecutionException("secret executor detail"))
                .when(dispatchExecutor).execute(any());
        var admitted = new java.util.concurrent.atomic.AtomicReference<com.java.bukae.project.entity.CommonReferenceAnalysisDispatch>();
        assertThatCode(() -> new org.springframework.transaction.support.TransactionTemplate(new AdmissionTransactionManager())
                .executeWithoutResult(status -> admitted.set(service.createPending(
                        analysis, analysis.getUserId(), "key", "hash", ideationInput())))).doesNotThrowAnyException();
        var dispatch = admitted.get();
        assertThat(dispatch.getStatus()).isEqualTo(com.java.bukae.project.entity.CommonReferenceAnalysisDispatchStatus.PENDING);
        verifyNoInteractions(transactionManager, gateway);
        when(repository.findTop20EligibleByStatusInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
                anyList(), anyList(), any(), any())).thenReturn(java.util.List.of(dispatch));
        when(repository.findById(dispatch.getDispatchId())).thenReturn(java.util.Optional.of(dispatch));
        when(repository.findByIdForUpdate(dispatch.getDispatchId())).thenReturn(java.util.Optional.of(dispatch));
        when(analysisRepository.findByCommonAnalysisIdAndUserIdForUpdate(analysis.getCommonAnalysisId(), analysis.getUserId()))
                .thenReturn(java.util.Optional.of(analysis));
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(gateway.startWorkflow(any(), eq(dispatch.getWorkflowId()))).thenReturn(
                com.java.bukae.project.workflow.ProjectWorkflowStartResult.started(dispatch.getWorkflowId(), "run"));

        service.dispatchDue();

        assertThat(dispatch.getStatus()).isEqualTo(com.java.bukae.project.entity.CommonReferenceAnalysisDispatchStatus.DISPATCHED);
    }

    private com.java.bukae.project.entity.CommonReferenceAnalysis pendingAdmission() {
        ReflectionTestUtils.setField(service, "enabled", true);
        ReflectionTestUtils.setField(service, "referenceIdeationEnabled", true);
        var analysis = com.java.bukae.project.entity.CommonReferenceAnalysis.createReferenceIdeation(
                UUID.randomUUID(), java.util.List.of(UUID.randomUUID(), UUID.randomUUID()), "key");
        ReflectionTestUtils.setField(analysis, "commonAnalysisId", UUID.randomUUID());
        when(repository.save(any())).thenAnswer(invocation -> {
            var dispatch = (com.java.bukae.project.entity.CommonReferenceAnalysisDispatch) invocation.getArgument(0);
            ReflectionTestUtils.setField(dispatch, "dispatchId", UUID.randomUUID());
            return dispatch;
        });
        doAnswer(invocation -> {
            queuedTasks.add(invocation.getArgument(0));
            return null;
        }).when(dispatchExecutor).execute(any());
        return analysis;
    }

    private java.util.Map<String, Object> ideationInput() {
        return java.util.Map.of("contractVersion", com.java.bukae.project.entity.CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1);
    }

    private static class AdmissionTransactionManager extends org.springframework.transaction.support.AbstractPlatformTransactionManager {
        @Override protected Object doGetTransaction() { return new Object(); }
        @Override protected void doBegin(Object transaction, TransactionDefinition definition) { }
        @Override protected void doCommit(org.springframework.transaction.support.DefaultTransactionStatus status) { }
        @Override protected void doRollback(org.springframework.transaction.support.DefaultTransactionStatus status) { }
    }

}
