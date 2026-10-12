package com.java.bukae.project.workflow.reference;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.entity.ReferenceAnalysisDispatch;
import com.java.bukae.project.entity.ReferenceAnalysisDispatchStatus;
import com.java.bukae.project.repository.ReferenceAnalysisDispatchRepository;
import com.java.bukae.project.repository.ReferenceAnalysisRepository;
import com.java.bukae.project.service.ReferenceAnalysisDispatchService;
import com.java.bukae.project.workflow.ProjectWorkflowStartResult;
import com.java.bukae.project.workflow.ReferenceAnalysisDispatchReadiness;
import com.java.bukae.project.workflow.TemporalWorkflowProperties;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.plan.PlanAccessService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.never;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ReferenceAnalysisDispatchServiceTest {

    @Mock private ReferenceAnalysisDispatchRepository dispatchRepository;
    @Mock private ReferenceAnalysisRepository referenceAnalysisRepository;
    @Mock private ReferenceAnalysisTemporalGateway temporalGateway;
    @Mock private AccountLifecycleFence accountLifecycleFence;
    @Mock private PlanAccessService planAccessService;
    @Spy private ObjectMapper objectMapper = new ObjectMapper();
    private TestTransactionManager transactionManager;
    private ReferenceAnalysisDispatchService service;
    private final QueuedExecutor dispatchExecutor = new QueuedExecutor();

    @BeforeEach
    void setUp() {
        transactionManager = new TestTransactionManager();
        service = new ReferenceAnalysisDispatchService(
                dispatchRepository,
                referenceAnalysisRepository,
                temporalGateway,
                objectMapper,
                transactionManager,
                accountLifecycleFence,
                planAccessService,
                readiness(true),
                dispatchExecutor
        , new com.java.bukae.project.persistence.DbWriteGate(16, 0), org.mockito.Mockito.mock(com.java.bukae.project.persistence.PersistenceTimeBudget.class));
    }

    private ReferenceAnalysisDispatchReadiness readiness(boolean enabled) {
        TemporalWorkflowProperties properties = new TemporalWorkflowProperties();
        properties.setDispatchEnabled(enabled);
        properties.setReferenceV2Enabled(enabled);
        ReferenceAnalysisDispatchReadiness readiness = new ReferenceAnalysisDispatchReadiness(properties);
        readiness.activate("test");
        return readiness;
    }

    @Test
    void admission_createsOneDeterministicProjectlessDispatchInput() {
        UUID analysisId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        ReferenceAnalysis analysis = ReferenceAnalysis.builder()
                .referenceAnalysisId(analysisId)
                .userId(userId)
                .sourceId(sourceId)
                .sourceUrl("https://youtu.be/video")
                .platform("YOUTUBE")
                .platformVideoId("video")
                .title("title")
                .idempotencyKey("request-1")
                .categories(Set.of())
                .build();
        given(dispatchRepository.findByReferenceAnalysisId(analysisId)).willReturn(Optional.empty());
        given(dispatchRepository.save(any())).willAnswer(invocation -> invocation.getArgument(0));

        ReferenceAnalysisDispatch dispatch = service.createPending(analysis);

        assertThat(dispatch.getStatus()).isEqualTo(ReferenceAnalysisDispatchStatus.PENDING);
        assertThat(dispatch.getWorkflowId()).isEqualTo("reference-analysis:" + analysisId);
        assertThat(dispatch.getRequestHash()).hasSize(64);
        assertThat(dispatch.getWorkflowInput())
                .containsEntry("schemaVersion", "reference-analysis-pipeline.v2")
                .containsEntry("referenceAnalysisId", analysisId)
                .containsEntry("sourceId", sourceId)
                .containsEntry("userId", userId)
                .doesNotContainKey("projectId");
        verify(dispatchRepository).save(dispatch);
    }

    @Test
    void workflowInput_preservesCanonicalSourceMappingWhenOptionalMetadataIsNull() {
        UUID analysisId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        String sourceUrl = "https://youtu.be/source-only";
        ReferenceAnalysis analysis = ReferenceAnalysis.builder()
                .referenceAnalysisId(analysisId)
                .userId(userId)
                .sourceId(sourceId)
                .sourceUrl(sourceUrl)
                .platform("YOUTUBE")
                .platformVideoId("source-only")
                .title(null)
                .idempotencyKey("source-only")
                .categories(Set.of())
                .build();

        Map<String, Object> input = service.workflowInput(analysis);
        @SuppressWarnings("unchecked")
        Map<String, Object> source = (Map<String, Object>) input.get("source");

        assertThat(input)
                .containsEntry("referenceAnalysisId", analysisId)
                .containsEntry("sourceId", sourceId);
        assertThat(source)
                .containsEntry("originalUrl", sourceUrl)
                .containsEntry("platform", "YOUTUBE")
                .containsEntry("platformVideoId", "source-only")
                .containsEntry("title", null)
                .containsEntry("memo", null)
                .containsEntry("categoryIds", List.of());
    }

    @Test
    void duplicateReferenceDispatch_returnsExistingRowWithoutSecondInsert() {
        ReferenceAnalysisDispatch existing = ReferenceAnalysisDispatch.pending(
                UUID.randomUUID(), UUID.randomUUID(), "key", "hash", "reference-analysis:id", Map.of());
        given(dispatchRepository.findByReferenceAnalysisId(existing.getReferenceAnalysisId()))
                .willReturn(Optional.of(existing));

        assertThat(service.createPending(ReferenceAnalysis.builder()
                .referenceAnalysisId(existing.getReferenceAnalysisId())
                .userId(existing.getUserId())
                .sourceId(UUID.randomUUID())
                .sourceUrl("https://youtu.be/video")
                .platform("YOUTUBE")
                .platformVideoId("video")
                .title("title")
                .idempotencyKey("key")
                .categories(Set.of())
                .build())).isSameAs(existing);
    }

    @Test
    void dispatchLeaseRecovery_requeuesAndDeadLettersAfterBoundedAttempts() {
        ReferenceAnalysisDispatch dispatch = ReferenceAnalysisDispatch.pending(
                UUID.randomUUID(), UUID.randomUUID(), "key", "hash", "reference-analysis:id", Map.of());
        LocalDateTime now = LocalDateTime.now();

        dispatch.markDispatching(now);
        assertThat(dispatch.isLeaseExpired(now.plusSeconds(60))).isTrue();
        dispatch.markLeaseExpired(now.plusSeconds(60));
        assertThat(dispatch.getStatus()).isEqualTo(ReferenceAnalysisDispatchStatus.FAILED);
        assertThat(dispatch.isDispatchable(now.plusSeconds(60))).isTrue();

        for (int attempt = dispatch.getAttemptCount(); attempt < 10; attempt++) {
            dispatch.markDispatching(now.plusSeconds(61 + attempt));
            dispatch.markFailed("Temporal unavailable", now.plusSeconds(62 + attempt));
        }

        assertThat(dispatch.getAttemptCount()).isEqualTo(10);
        assertThat(dispatch.markFailed("final failure", now.plusSeconds(100))).isTrue();
        assertThat(dispatch.getStatus()).isEqualTo(ReferenceAnalysisDispatchStatus.DEAD_LETTERED);
        assertThat(dispatch.isDispatchable(now.plusSeconds(101))).isFalse();
    }

    @Test
    void dispatchById_usesRequiresNewForClaimAndSuccessfulStateWrite() {
        UUID dispatchId = UUID.randomUUID();
        ReferenceAnalysisDispatch dispatch = dispatchFor(UUID.randomUUID());
        ReferenceAnalysis analysis = analysisFor(dispatch);
        given(dispatchRepository.findById(dispatchId)).willReturn(Optional.of(dispatch));
        given(dispatchRepository.findByIdForUpdate(dispatchId)).willReturn(Optional.of(dispatch));
        given(referenceAnalysisRepository.findByReferenceAnalysisIdAndUserIdForUpdate(
                dispatch.getReferenceAnalysisId(), dispatch.getUserId())).willReturn(Optional.of(analysis));
        given(temporalGateway.startWorkflow(any()))
                .willReturn(ProjectWorkflowStartResult.started(dispatch.getWorkflowId(), "run-1"));
        ReflectionTestUtils.setField(service, "enabled", true);

        service.dispatchById(dispatchId);

        assertThat(transactionManager.propagationBehaviors())
                .containsExactly(
                        TransactionDefinition.PROPAGATION_REQUIRES_NEW,
                        TransactionDefinition.PROPAGATION_REQUIRES_NEW
                );
        assertThat(dispatch.getStatus()).isEqualTo(ReferenceAnalysisDispatchStatus.DISPATCHED);
        assertThat(dispatch.getLastRunId()).isEqualTo("run-1");
        verify(temporalGateway).startWorkflow(any());
    }

    @Test
    void dispatchById_doesNothingWhileReadinessLatchIsClosed() {
        UUID dispatchId = UUID.randomUUID();
        ReferenceAnalysisDispatch dispatch = dispatchFor(UUID.randomUUID());
        TemporalWorkflowProperties properties = new TemporalWorkflowProperties();
        properties.setDispatchEnabled(true);
        ReferenceAnalysisDispatchReadiness blocked = new ReferenceAnalysisDispatchReadiness(properties);
        service = new ReferenceAnalysisDispatchService(
                dispatchRepository, referenceAnalysisRepository, temporalGateway,
                objectMapper, transactionManager, accountLifecycleFence, planAccessService, blocked, dispatchExecutor, new com.java.bukae.project.persistence.DbWriteGate(16, 0), org.mockito.Mockito.mock(com.java.bukae.project.persistence.PersistenceTimeBudget.class));

        service.dispatchById(dispatchId);

        assertThat(dispatch.getStatus()).isEqualTo(ReferenceAnalysisDispatchStatus.PENDING);
        org.mockito.Mockito.verifyNoInteractions(temporalGateway);
    }

    @Test
    void dispatchById_usesRequiresNewForClaimAndFailureStateWrite() {
        UUID dispatchId = UUID.randomUUID();
        ReferenceAnalysisDispatch dispatch = dispatchFor(UUID.randomUUID());
        ReferenceAnalysis analysis = analysisFor(dispatch);
        given(dispatchRepository.findById(dispatchId)).willReturn(Optional.of(dispatch));
        given(dispatchRepository.findByIdForUpdate(dispatchId)).willReturn(Optional.of(dispatch));
        given(referenceAnalysisRepository.findByReferenceAnalysisIdAndUserIdForUpdate(
                dispatch.getReferenceAnalysisId(), dispatch.getUserId())).willReturn(Optional.of(analysis));
        given(temporalGateway.startWorkflow(any()))
                .willThrow(new IllegalStateException("Temporal unavailable"));
        ReflectionTestUtils.setField(service, "enabled", true);

        service.dispatchById(dispatchId);

        assertThat(transactionManager.propagationBehaviors())
                .containsExactly(
                        TransactionDefinition.PROPAGATION_REQUIRES_NEW,
                        TransactionDefinition.PROPAGATION_REQUIRES_NEW
                );
        assertThat(dispatch.getStatus()).isEqualTo(ReferenceAnalysisDispatchStatus.FAILED);
        verify(temporalGateway).startWorkflow(any());
    }

    @Test
    void committedAdmissionOnlyEnqueuesDispatchUntilWorkerRuns() {
        ReferenceAnalysisDispatch dispatch = pendingAdmission();
        var transaction = new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        transaction.executeWithoutResult(status -> {
            service.createPending(analysisFor(dispatch));
            assertThat(dispatchExecutor.tasks).isEmpty();
        });

        assertThat(dispatchExecutor.tasks).hasSize(1);
        assertThat(dispatch.getStatus()).isEqualTo(ReferenceAnalysisDispatchStatus.PENDING);
        verify(dispatchRepository, never()).findById(dispatch.getDispatchId());
        stubSuccessfulDispatch(dispatch);

        dispatchExecutor.tasks.removeFirst().run();

        assertThat(dispatch.getStatus()).isEqualTo(ReferenceAnalysisDispatchStatus.DISPATCHED);
    }

    @Test
    void rolledBackAdmissionNeverEnqueuesDispatch() {
        ReferenceAnalysisDispatch dispatch = pendingAdmission();
        new org.springframework.transaction.support.TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            service.createPending(analysisFor(dispatch));
            status.setRollbackOnly();
        });

        assertThat(dispatchExecutor.tasks).isEmpty();
        verify(dispatchRepository, never()).findById(dispatch.getDispatchId());
        org.mockito.Mockito.verifyNoInteractions(temporalGateway);
    }

    @Test
    void admissionWithoutSynchronizationEnqueuesAndWorkerRechecksReadiness() {
        ReferenceAnalysisDispatch dispatch = pendingAdmission();
        service.createPending(analysisFor(dispatch));
        assertThat(dispatchExecutor.tasks).hasSize(1);
        ((ReferenceAnalysisDispatchReadiness) ReflectionTestUtils.getField(service, "readiness")).block("test");

        dispatchExecutor.tasks.removeFirst().run();

        verify(dispatchRepository, never()).findById(dispatch.getDispatchId());
        assertThat(dispatch.getStatus()).isEqualTo(ReferenceAnalysisDispatchStatus.PENDING);
    }

    @Test
    void rejectedEnqueueLeavesPendingAndSchedulerCanRecover() {
        ReferenceAnalysisDispatch dispatch = pendingAdmission();
        dispatchExecutor.reject = true;
        assertThatCode(() -> new org.springframework.transaction.support.TransactionTemplate(transactionManager)
                .executeWithoutResult(status -> service.createPending(analysisFor(dispatch))))
                .doesNotThrowAnyException();
        assertThat(dispatch.getStatus()).isEqualTo(ReferenceAnalysisDispatchStatus.PENDING);
        assertThat(dispatchExecutor.tasks).isEmpty();
        verify(dispatchRepository, never()).findById(dispatch.getDispatchId());
        stubSuccessfulDispatch(dispatch);
        given(dispatchRepository.findTop20ByStatusInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(any(), any()))
                .willReturn(List.of(dispatch));

        service.dispatchDue();

        assertThat(dispatch.getStatus()).isEqualTo(ReferenceAnalysisDispatchStatus.DISPATCHED);
    }

    @Test
    void workerClaimTransactionFailureDoesNotEscapeTaskOrChangePendingRow() {
        ReferenceAnalysisDispatch dispatch = pendingAdmission();
        service.createPending(analysisFor(dispatch));
        transactionManager.beginFailure = new IllegalStateException("secret database detail");

        assertThatCode(() -> dispatchExecutor.tasks.removeFirst().run()).doesNotThrowAnyException();

        assertThat(dispatch.getStatus()).isEqualTo(ReferenceAnalysisDispatchStatus.PENDING);
        org.mockito.Mockito.verifyNoInteractions(temporalGateway);
    }

    @Test
    void confirmedTemporalStartWithDbAcknowledgementFailureDoesNotDeadLetterTenthAttempt() {
        ReferenceAnalysisDispatch dispatch = dispatchFor(UUID.randomUUID());
        ReflectionTestUtils.setField(dispatch, "dispatchId", UUID.randomUUID());
        ReflectionTestUtils.setField(dispatch, "attemptCount", 9);
        ReflectionTestUtils.setField(service, "enabled", true);
        ReferenceAnalysis analysis = analysisFor(dispatch);
        given(dispatchRepository.findById(dispatch.getDispatchId())).willReturn(Optional.of(dispatch));
        given(dispatchRepository.findByIdForUpdate(dispatch.getDispatchId())).willReturn(Optional.of(dispatch));
        given(referenceAnalysisRepository.findByReferenceAnalysisIdAndUserIdForUpdate(
                dispatch.getReferenceAnalysisId(), dispatch.getUserId())).willReturn(Optional.of(analysis));
        given(temporalGateway.startWorkflow(any())).willAnswer(invocation -> {
            transactionManager.beginFailure = new org.springframework.dao.QueryTimeoutException("acknowledgement DB timeout");
            return ProjectWorkflowStartResult.started(dispatch.getWorkflowId(), "run-confirmed");
        });

        assertThatCode(() -> service.dispatchById(dispatch.getDispatchId())).doesNotThrowAnyException();

        assertThat(dispatch.getStatus()).isEqualTo(ReferenceAnalysisDispatchStatus.DISPATCHING);
        assertThat(dispatch.getAttemptCount()).isEqualTo(10);
        assertThat(analysis.isTerminal()).isFalse();
        verify(planAccessService, never()).fail(any(), any());
        verify(temporalGateway).startWorkflow(any());
    }

    private ReferenceAnalysisDispatch pendingAdmission() {
        ReferenceAnalysisDispatch dispatch = dispatchFor(UUID.randomUUID());
        ReflectionTestUtils.setField(dispatch, "dispatchId", UUID.randomUUID());
        given(dispatchRepository.save(any())).willReturn(dispatch);
        ReflectionTestUtils.setField(service, "enabled", true);
        return dispatch;
    }

    private void stubSuccessfulDispatch(ReferenceAnalysisDispatch dispatch) {
        given(dispatchRepository.findById(dispatch.getDispatchId())).willReturn(Optional.of(dispatch));
        given(dispatchRepository.findByIdForUpdate(dispatch.getDispatchId())).willReturn(Optional.of(dispatch));
        given(referenceAnalysisRepository.findByReferenceAnalysisIdAndUserIdForUpdate(
                dispatch.getReferenceAnalysisId(), dispatch.getUserId())).willReturn(Optional.of(analysisFor(dispatch)));
        given(temporalGateway.startWorkflow(any()))
                .willReturn(ProjectWorkflowStartResult.started(dispatch.getWorkflowId(), "run-1"));
    }

    private static class QueuedExecutor implements java.util.concurrent.Executor {
        private final List<Runnable> tasks = new ArrayList<>();
        private boolean reject;

        @Override
        public void execute(Runnable task) {
            if (reject) throw new java.util.concurrent.RejectedExecutionException("secret executor detail");
            tasks.add(task);
        }
    }

    private ReferenceAnalysisDispatch dispatchFor(UUID referenceAnalysisId) {
        ReferenceAnalysis analysis = ReferenceAnalysis.builder()
                .referenceAnalysisId(referenceAnalysisId)
                .userId(UUID.randomUUID())
                .sourceId(UUID.randomUUID())
                .sourceUrl("https://youtu.be/video")
                .platform("YOUTUBE")
                .platformVideoId("video")
                .title("title")
                .idempotencyKey("key")
                .categories(Set.of())
                .build();
        Map<String, Object> input = service.workflowInput(analysis);
        input.put("requestHash", "request-hash");
        return ReferenceAnalysisDispatch.pending(
                referenceAnalysisId,
                analysis.getUserId(),
                analysis.getIdempotencyKey(),
                "request-hash",
                "reference-analysis:" + referenceAnalysisId,
                input
        );
    }

    private ReferenceAnalysis analysisFor(ReferenceAnalysisDispatch dispatch) {
        return ReferenceAnalysis.builder()
                .referenceAnalysisId(dispatch.getReferenceAnalysisId())
                .userId(dispatch.getUserId())
                .sourceId(UUID.randomUUID())
                .sourceUrl("https://youtu.be/video")
                .platform("YOUTUBE")
                .platformVideoId("video")
                .title("title")
                .idempotencyKey(dispatch.getIdempotencyKey())
                .categories(Set.of())
                .build();
    }

    private static class TestTransactionManager extends AbstractPlatformTransactionManager {
        private final List<Integer> propagationBehaviors = new ArrayList<>();
        private RuntimeException beginFailure;

        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
            if (beginFailure != null) throw beginFailure;
            propagationBehaviors.add(definition.getPropagationBehavior());
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
        }

        private List<Integer> propagationBehaviors() {
            return propagationBehaviors;
        }
    }
}
