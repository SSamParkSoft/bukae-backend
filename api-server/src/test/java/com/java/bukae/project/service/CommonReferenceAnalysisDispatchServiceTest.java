package com.java.bukae.project.service;

import com.java.bukae.project.repository.CommonReferenceAnalysisDispatchRepository;
import com.java.bukae.project.workflow.common.CommonReferenceAnalysisTemporalGateway;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class CommonReferenceAnalysisDispatchServiceTest {
    private final CommonReferenceAnalysisDispatchRepository repository = mock(CommonReferenceAnalysisDispatchRepository.class);
    private final CommonReferenceAnalysisTemporalGateway gateway = mock(CommonReferenceAnalysisTemporalGateway.class);
    private final PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
    private final CommonReferenceAnalysisDispatchService service =
            new CommonReferenceAnalysisDispatchService(repository, gateway, transactionManager);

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
        when(repository.findById(dispatchId)).thenReturn(java.util.Optional.of(dispatch));
        when(repository.findByIdForUpdate(dispatchId)).thenReturn(java.util.Optional.of(dispatch));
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
}
