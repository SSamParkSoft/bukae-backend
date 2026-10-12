package com.java.bukae.project.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.project.repository.ReferenceAnalysisDispatchRepository;
import com.java.bukae.project.repository.ReferenceAnalysisRepository;
import com.java.bukae.project.workflow.ReferenceAnalysisDispatchReadiness;
import com.java.bukae.project.workflow.reference.ReferenceAnalysisTemporalGateway;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.plan.PlanAccessService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.UUID;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReferenceAnalysisDispatchServiceTest {

    @Mock
    private ReferenceAnalysisDispatchRepository dispatchRepository;
    @Mock
    private ReferenceAnalysisRepository referenceAnalysisRepository;
    @Mock
    private ReferenceAnalysisTemporalGateway temporalGateway;
    @Mock
    private ObjectMapper objectMapper;
    @Mock
    private PlatformTransactionManager transactionManager;
    @Mock
    private AccountLifecycleFence accountLifecycleFence;
    @Mock
    private PlanAccessService planAccessService;
    @Mock
    private ReferenceAnalysisDispatchReadiness readiness;

    private ReferenceAnalysisDispatchService service;

    @BeforeEach
    void setUp() {
        service = new ReferenceAnalysisDispatchService(
                dispatchRepository,
                referenceAnalysisRepository,
                temporalGateway,
                objectMapper,
                transactionManager,
                accountLifecycleFence,
                planAccessService,
                readiness,
                Runnable::run
        , new com.java.bukae.project.persistence.DbWriteGate(16, 0), org.mockito.Mockito.mock(com.java.bukae.project.persistence.PersistenceTimeBudget.class));
        ReflectionTestUtils.setField(service, "enabled", true);
        when(readiness.isDispatchEnabled()).thenReturn(false);
    }

    @Test
    void directDispatchDoesNotClaimWhenCapabilityIsBlocked() {
        UUID dispatchId = UUID.randomUUID();

        service.dispatchById(dispatchId);

        verify(dispatchRepository, never()).findByIdForUpdate(dispatchId);
        verify(temporalGateway, never()).startWorkflow(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void scheduledDispatchDoesNotQueryDueRowsWhenCapabilityIsBlocked() {
        service.dispatchDue();

        verify(dispatchRepository, never()).findTop20ByStatusInAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
                org.mockito.ArgumentMatchers.anyList(),
                org.mockito.ArgumentMatchers.any()
        );
    }
}
