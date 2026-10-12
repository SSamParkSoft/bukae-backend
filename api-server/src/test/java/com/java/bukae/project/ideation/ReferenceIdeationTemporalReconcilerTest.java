package com.java.bukae.project.ideation;

import com.java.bukae.project.entity.CommonReferenceAnalysis;
import com.java.bukae.project.entity.CommonReferenceAnalysisDispatch;
import com.java.bukae.project.entity.CommonReferenceAnalysisStatus;
import com.java.bukae.project.repository.CommonReferenceAnalysisDispatchRepository;
import com.java.bukae.project.repository.CommonReferenceAnalysisRepository;
import com.java.bukae.project.workflow.TemporalWorkflowProperties;
import io.temporal.api.common.v1.WorkflowExecution;
import io.temporal.api.enums.v1.WorkflowExecutionStatus;
import io.temporal.api.workflow.v1.WorkflowExecutionInfo;
import io.temporal.api.workflowservice.v1.DescribeWorkflowExecutionResponse;
import io.temporal.serviceclient.WorkflowServiceStubs;
import io.temporal.api.workflowservice.v1.WorkflowServiceGrpc;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ReferenceIdeationTemporalReconcilerTest {
    @Mock CommonReferenceAnalysisRepository analysisRepository;
    @Mock CommonReferenceAnalysisDispatchRepository dispatchRepository;
    @Mock ReferenceIdeationService ideationService;
    @Mock WorkflowServiceStubs stubs;
    @Mock ObjectProvider<WorkflowServiceStubs> stubsProvider;
    @Mock WorkflowServiceGrpc.WorkflowServiceBlockingStub blockingStub;
    @Mock PlatformTransactionManager transactionManager;
    @Mock com.java.bukae.user.service.account.AccountLifecycleFence accountLifecycleFence;
    private ReferenceIdeationTemporalReconciler reconciler;
    private CommonReferenceAnalysis analysis;
    private CommonReferenceAnalysisDispatch dispatch;

    @BeforeEach
    void setUp() {
        TemporalWorkflowProperties properties = new TemporalWorkflowProperties();
        properties.setNamespace("test");
        reconciler = new ReferenceIdeationTemporalReconciler(analysisRepository, dispatchRepository,
                ideationService, stubsProvider, properties, transactionManager, new com.java.bukae.project.persistence.DbWriteGate(16, 0), org.mockito.Mockito.mock(com.java.bukae.project.persistence.PersistenceTimeBudget.class), accountLifecycleFence);
        UUID userId = UUID.randomUUID();
        UUID id = UUID.randomUUID();
        analysis = CommonReferenceAnalysis.createReferenceIdeation(userId,
                List.of(UUID.randomUUID(), UUID.randomUUID()), "key");
        ReflectionTestUtils.setField(analysis, "commonAnalysisId", id);
        analysis.markAnalyzing();
        dispatch = CommonReferenceAnalysisDispatch.pending(id, userId, "key", "hash", "workflow", Map.of());
        dispatch.markDispatching(LocalDateTime.now());
        dispatch.markDispatched("run-1", LocalDateTime.now());
        org.mockito.Mockito.lenient().when(analysisRepository.findTopAdmittedIdeationCandidates(any(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(analysis));
        org.mockito.Mockito.lenient().when(stubsProvider.getIfAvailable()).thenReturn(stubs);
        org.mockito.Mockito.lenient().when(dispatchRepository.findByCommonAnalysisId(id)).thenReturn(Optional.of(dispatch));
        org.mockito.Mockito.lenient().when(stubs.blockingStub()).thenReturn(blockingStub);
        org.mockito.Mockito.lenient().when(blockingStub.withDeadlineAfter(anyLong(), any(TimeUnit.class))).thenReturn(blockingStub);
        org.mockito.Mockito.lenient().when(analysisRepository.findByCommonAnalysisIdAndUserIdForUpdate(id, userId)).thenReturn(Optional.of(analysis));
        org.mockito.Mockito.lenient().when(dispatchRepository.findByCommonAnalysisIdForUpdate(id)).thenReturn(Optional.of(dispatch));
        org.mockito.Mockito.lenient().when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
    }

    @Test
    void timedOutExecutionFailsOnlyTheMatchingAdmittedRun() {
        describeAs(WorkflowExecutionStatus.WORKFLOW_EXECUTION_STATUS_TIMED_OUT);

        reconciler.reconcileBatch();

        verify(ideationService).recordIdeationFailure(analysis.getUserId(), analysis.getCommonAnalysisId(),
                "EXPIRED", "workflow", "run-1", "hash");
        assertThat(analysis.getStatus()).isEqualTo(CommonReferenceAnalysisStatus.ANALYZING);
    }

    @Test
    void runningExecutionDoesNotChangeDatabaseState() {
        describeAs(WorkflowExecutionStatus.WORKFLOW_EXECUTION_STATUS_RUNNING);

        reconciler.reconcileBatch();

        verify(ideationService, never()).recordIdeationFailure(any(), any(), any(), any(), any(), any());
        assertThat(analysis.getStatus()).isEqualTo(CommonReferenceAnalysisStatus.ANALYZING);
    }

    @Test
    void transportUnknownDoesNotMarkTheOperationFailed() {
        given(blockingStub.describeWorkflowExecution(any())).willThrow(new IllegalStateException("network"));

        reconciler.reconcileBatch();

        verify(ideationService, never()).recordIdeationFailure(any(), any(), any(), any(), any(), any());
    }

    @Test
    void completedExecutionDoesNotInferFailureFromMissingDatabaseResult() {
        describeAs(WorkflowExecutionStatus.WORKFLOW_EXECUTION_STATUS_COMPLETED);

        reconciler.reconcileBatch();

        verify(ideationService, never()).recordIdeationFailure(any(), any(), any(), any(), any(), any());
    }

    @Test
    void shortSweepWrapsAndRevisitsStillRunningCandidate() {
        given(analysisRepository.findTopAdmittedIdeationCandidates(any(), any(), any(), any(), any(), any()))
                .willReturn(List.of(analysis), List.of(analysis));
        given(blockingStub.describeWorkflowExecution(any())).willReturn(
                describeResponse(WorkflowExecutionStatus.WORKFLOW_EXECUTION_STATUS_RUNNING),
                describeResponse(WorkflowExecutionStatus.WORKFLOW_EXECUTION_STATUS_TIMED_OUT));

        reconciler.reconcileBatch();
        reconciler.reconcileBatch();

        verify(ideationService).recordIdeationFailure(analysis.getUserId(), analysis.getCommonAnalysisId(),
                "EXPIRED", "workflow", "run-1", "hash");
    }

    private void describeAs(WorkflowExecutionStatus status) {
        given(blockingStub.describeWorkflowExecution(any())).willReturn(describeResponse(status));
    }

    private DescribeWorkflowExecutionResponse describeResponse(WorkflowExecutionStatus status) {
        return DescribeWorkflowExecutionResponse.newBuilder()
                        .setWorkflowExecutionInfo(WorkflowExecutionInfo.newBuilder()
                                .setExecution(WorkflowExecution.newBuilder()
                                        .setWorkflowId("workflow").setRunId("run-1").build())
                                .setStatus(status).build())
                        .build();
    }
}
