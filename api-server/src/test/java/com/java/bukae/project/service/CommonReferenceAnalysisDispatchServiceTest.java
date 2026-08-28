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
        ReflectionTestUtils.setField(service, "commonReferenceV3Enabled", false);

        service.dispatchDue();
        assertThatThrownBy(() -> service.createPending(null, UUID.randomUUID(), "key", "hash", java.util.Map.of()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("common reference dispatch is fenced");
        verifyNoInteractions(repository, gateway, transactionManager);
    }

    @Test
    void openFenceClaimsInsideRequiresNewTransactionBeforeStartingWorkflow() {
        ReflectionTestUtils.setField(service, "enabled", true);
        ReflectionTestUtils.setField(service, "commonReferenceV3Enabled", true);
        var dispatch = com.java.bukae.project.entity.CommonReferenceAnalysisDispatch.pending(
                UUID.randomUUID(), UUID.randomUUID(), "key", "hash", "workflow", java.util.Map.of());
        UUID dispatchId = UUID.randomUUID();
        ReflectionTestUtils.setField(dispatch, "dispatchId", dispatchId);
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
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
}
