package com.java.bukae.project.integration;

import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.entity.ReferenceAnalysisDispatch;
import com.java.bukae.project.entity.ReferenceAnalysisDispatchStatus;
import com.java.bukae.project.repository.ReferenceAnalysisDispatchRepository;
import com.java.bukae.project.repository.ReferenceAnalysisRepository;
import com.java.bukae.project.service.ReferenceAnalysisDispatchService;
import com.java.bukae.project.workflow.ProjectWorkflowStartResult;
import com.java.bukae.project.workflow.ReferenceAnalysisDispatchReadiness;
import com.java.bukae.project.workflow.TemporalRuntimeDiagnostics;
import com.java.bukae.project.workflow.reference.ReferenceAnalysisPipelineRequest;
import com.java.bukae.project.workflow.reference.ReferenceAnalysisTemporalGateway;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.plan.PlanAccessService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.task.scheduling.enabled=false",
        "app.temporal.dispatch-enabled=true",
        "app.temporal.reference-v2-enabled=true"
})
class ReferenceAnalysisAfterCommitDispatchIntegrationTest {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ReferenceAnalysisRepository referenceAnalysisRepository;

    @Autowired
    private ReferenceAnalysisDispatchRepository dispatchRepository;

    @Autowired
    private ReferenceAnalysisDispatchService dispatchService;

    @Autowired
    private ReferenceAnalysisDispatchReadiness dispatchReadiness;

    @MockitoBean
    private TemporalRuntimeDiagnostics temporalRuntimeDiagnostics;

    @MockitoBean
    private ReferenceAnalysisTemporalGateway temporalGateway;

    @MockitoBean
    private AccountLifecycleFence accountLifecycleFence;

    @MockitoBean
    private PlanAccessService planAccessService;

    @Test
    @DisplayName("Reference 분석 admission commit 후 dispatch는 독립 트랜잭션에서 정확히 한 번 실행된다")
    void createPending_shouldDispatchAfterCommitInNewTransaction() {
        User user = userRepository.saveAndFlush(User.builder()
                .email("reference-after-commit-" + UUID.randomUUID() + "@example.com")
                .name("reference-after-commit")
                .provider("test")
                .providerId("reference-after-commit-" + UUID.randomUUID())
                .build());
        ReferenceAnalysis analysis = referenceAnalysisRepository.saveAndFlush(ReferenceAnalysis.create(
                user.getId(),
                UUID.randomUUID(),
                "https://youtu.be/reference-video",
                "YOUTUBE",
                "reference-video",
                "reference",
                null,
                "reference-after-commit-key",
                Set.of()
        ));
        given(temporalGateway.startWorkflow(any(ReferenceAnalysisPipelineRequest.class)))
                .willReturn(ProjectWorkflowStartResult.started(
                        "reference-analysis:" + analysis.getReferenceAnalysisId(),
                        "run-after-commit"
                ));
        ReflectionTestUtils.setField(dispatchService, "enabled", true);
        dispatchReadiness.activate("test-ready");

        dispatchService.createPending(analysis);

        assertThatCode(() -> {
            TestTransaction.flagForCommit();
            TestTransaction.end();
        }).doesNotThrowAnyException();

        verify(temporalGateway, times(1)).startWorkflow(any(ReferenceAnalysisPipelineRequest.class));
        ReferenceAnalysisDispatch dispatch = dispatchRepository
                .findByReferenceAnalysisId(analysis.getReferenceAnalysisId())
                .orElseThrow();
        assertThat(dispatch.getStatus()).isEqualTo(ReferenceAnalysisDispatchStatus.DISPATCHED);
        assertThat(dispatch.getAttemptCount()).isEqualTo(1);
        assertThat(dispatch.getWorkflowId())
                .isEqualTo("reference-analysis:" + analysis.getReferenceAnalysisId());
        assertThat(dispatch.getLastRunId()).isEqualTo("run-after-commit");
    }
}
