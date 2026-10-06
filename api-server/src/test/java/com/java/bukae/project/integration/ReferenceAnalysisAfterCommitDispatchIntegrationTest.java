package com.java.bukae.project.integration;

import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.entity.ReferenceAnalysisDispatch;
import com.java.bukae.project.entity.ReferenceAnalysisDispatchStatus;
import com.java.bukae.project.entity.CommonReferenceAnalysis;
import com.java.bukae.project.entity.CommonReferenceAnalysisDispatchStatus;
import com.java.bukae.project.repository.CommonReferenceAnalysisDispatchRepository;
import com.java.bukae.project.repository.CommonReferenceAnalysisRepository;
import com.java.bukae.project.repository.ReferenceAnalysisDispatchRepository;
import com.java.bukae.project.repository.ReferenceAnalysisRepository;
import com.java.bukae.project.service.ReferenceAnalysisDispatchService;
import com.java.bukae.project.service.CommonReferenceAnalysisDispatchService;
import com.java.bukae.project.workflow.ProjectWorkflowStartResult;
import com.java.bukae.project.workflow.ReferenceAnalysisDispatchReadiness;
import com.java.bukae.project.workflow.TemporalRuntimeDiagnostics;
import com.java.bukae.project.workflow.reference.ReferenceAnalysisPipelineRequest;
import com.java.bukae.project.workflow.reference.ReferenceAnalysisTemporalGateway;
import com.java.bukae.project.workflow.common.CommonReferenceAnalysisTemporalGateway;
import com.zaxxer.hikari.HikariDataSource;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.plan.PlanAccessService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.awaitility.Awaitility.await;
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
        "spring.datasource.hikari.maximum-pool-size=10",
        "spring.datasource.hikari.minimum-idle=10",
        "spring.datasource.hikari.connection-timeout=1000",
        "app.temporal.reference-dispatch-interval-ms=3600000",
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

    @Autowired private CommonReferenceAnalysisRepository commonAnalysisRepository;
    @Autowired private CommonReferenceAnalysisDispatchRepository commonDispatchRepository;
    @Autowired private CommonReferenceAnalysisDispatchService commonDispatchService;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private DataSource dataSource;

    @MockitoBean
    private TemporalRuntimeDiagnostics temporalRuntimeDiagnostics;

    @MockitoBean
    private ReferenceAnalysisTemporalGateway temporalGateway;

    @MockitoBean private CommonReferenceAnalysisTemporalGateway commonTemporalGateway;

    @MockitoBean
    private AccountLifecycleFence accountLifecycleFence;

    @MockitoBean
    private PlanAccessService planAccessService;

    @BeforeEach
    void enableDispatch() {
        ReflectionTestUtils.setField(dispatchService, "enabled", true);
        ReflectionTestUtils.setField(commonDispatchService, "enabled", true);
        ReflectionTestUtils.setField(commonDispatchService, "referenceIdeationEnabled", true);
        dispatchReadiness.activate("test-ready");
    }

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

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            ReferenceAnalysisDispatch dispatch = dispatchRepository
                    .findByReferenceAnalysisId(analysis.getReferenceAnalysisId()).orElseThrow();
            assertThat(dispatch.getStatus()).isEqualTo(ReferenceAnalysisDispatchStatus.DISPATCHED);
            assertThat(dispatch.getAttemptCount()).isEqualTo(1);
            assertThat(dispatch.getWorkflowId())
                    .isEqualTo("reference-analysis:" + analysis.getReferenceAnalysisId());
            assertThat(dispatch.getLastRunId()).isEqualTo("run-after-commit");
        });
        verify(temporalGateway, times(1)).startWorkflow(any(ReferenceAnalysisPipelineRequest.class));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void tenConcurrentReferenceCommitsDispatchWithOnlyTenConnections() throws Exception {
        given(temporalGateway.startWorkflow(any())).willAnswer(invocation -> {
            ReferenceAnalysisPipelineRequest request = invocation.getArgument(0);
            return ProjectWorkflowStartResult.started(request.workflowId(), "run-concurrent");
        });
        List<UUID> ids = concurrentAdmissions(false);
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            for (UUID id : ids) {
                var dispatch = dispatchRepository.findByReferenceAnalysisId(id).orElseThrow();
                assertThat(dispatch.getStatus()).isEqualTo(ReferenceAnalysisDispatchStatus.DISPATCHED);
                assertThat(dispatch.getAttemptCount()).isEqualTo(1);
            }
        });
        verify(temporalGateway, times(10)).startWorkflow(any());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void tenConcurrentIdeationCommitsDispatchWithOnlyTenConnections() throws Exception {
        given(commonTemporalGateway.startWorkflow(any(), any())).willAnswer(invocation ->
                ProjectWorkflowStartResult.started(invocation.getArgument(1), "run-concurrent"));
        List<UUID> ids = concurrentAdmissions(true);
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            for (UUID id : ids) {
                var dispatch = commonDispatchRepository.findByCommonAnalysisId(id).orElseThrow();
                assertThat(dispatch.getStatus()).isEqualTo(CommonReferenceAnalysisDispatchStatus.DISPATCHED);
                assertThat(dispatch.getAttemptCount()).isEqualTo(1);
            }
        });
        verify(commonTemporalGateway, times(10)).startWorkflow(any(), any());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void admissionReturnsAndReleasesConnectionWhileTemporalStartIsStillWaiting() throws Exception {
        CountDownLatch temporalStarted = new CountDownLatch(1);
        CountDownLatch allowTemporalResponse = new CountDownLatch(1);
        given(temporalGateway.startWorkflow(any())).willAnswer(invocation -> {
            temporalStarted.countDown();
            if (!allowTemporalResponse.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Temporal response was not released");
            }
            ReferenceAnalysisPipelineRequest request = invocation.getArgument(0);
            return ProjectWorkflowStartResult.started(request.workflowId(), "run-delayed");
        });
        UUID id;
        try (var executor = Executors.newSingleThreadExecutor()) {
            try {
                Future<UUID> admission = executor.submit(() -> new TransactionTemplate(transactionManager)
                        .execute(status -> {
                            User user = userRepository.saveAndFlush(User.builder()
                                    .email("delayed-dispatch-" + UUID.randomUUID() + "@example.com")
                                    .name("delayed-dispatch").provider("test")
                                    .providerId(UUID.randomUUID().toString()).build());
                            ReferenceAnalysis analysis = referenceAnalysisRepository.saveAndFlush(
                                    ReferenceAnalysis.create(user.getId(), UUID.randomUUID(),
                                            "https://youtu.be/delayed-dispatch", "YOUTUBE", "delayed-dispatch",
                                            "reference", null, UUID.randomUUID().toString(), Set.of()));
                            dispatchService.createPending(analysis);
                            return analysis.getReferenceAnalysisId();
                        }));
                assertThat(temporalStarted.await(10, TimeUnit.SECONDS)).isTrue();
                id = admission.get(2, TimeUnit.SECONDS);
                assertThat(allowTemporalResponse.getCount()).isEqualTo(1);
                assertThat(((HikariDataSource) dataSource).getHikariPoolMXBean().getActiveConnections()).isZero();
            } finally {
                allowTemporalResponse.countDown();
            }
        }
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(dispatchRepository.findByReferenceAnalysisId(id).orElseThrow().getStatus())
                        .isEqualTo(ReferenceAnalysisDispatchStatus.DISPATCHED));
    }

    private List<UUID> concurrentAdmissions(boolean ideation) throws Exception {
        assertThat(dataSource).isInstanceOf(HikariDataSource.class);
        assertThat(((HikariDataSource) dataSource).getMaximumPoolSize()).isEqualTo(10);
        CyclicBarrier committed = new CyclicBarrier(10);
        List<Future<UUID>> futures = new ArrayList<>();
        try (var executor = Executors.newFixedThreadPool(10)) {
            for (int i = 0; i < 10; i++) {
                futures.add(executor.submit(() -> new TransactionTemplate(transactionManager).execute(status -> {
                    User user = userRepository.saveAndFlush(User.builder()
                            .email("pool-regression-" + UUID.randomUUID() + "@example.com")
                            .name("pool-regression").provider("test")
                            .providerId(UUID.randomUUID().toString()).build());
                    // All ten committed transactions still own their connections when dispatch begins.
                    TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            try {
                                committed.await(10, TimeUnit.SECONDS);
                            } catch (Exception exception) {
                                throw new IllegalStateException("Concurrent commit barrier failed", exception);
                            }
                        }
                    });
                    if (ideation) {
                        CommonReferenceAnalysis analysis = commonAnalysisRepository.saveAndFlush(
                                CommonReferenceAnalysis.createReferenceIdeation(user.getId(),
                                        List.of(UUID.randomUUID(), UUID.randomUUID()), UUID.randomUUID().toString()));
                        commonDispatchService.createPending(analysis, user.getId(), analysis.getIdempotencyKey(),
                                "request-hash", Map.of("contractVersion", CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1));
                        return analysis.getCommonAnalysisId();
                    }
                    ReferenceAnalysis analysis = referenceAnalysisRepository.saveAndFlush(ReferenceAnalysis.create(
                            user.getId(), UUID.randomUUID(), "https://youtu.be/pool-regression", "YOUTUBE",
                            "pool-regression", "reference", null, UUID.randomUUID().toString(), Set.of()));
                    dispatchService.createPending(analysis);
                    return analysis.getReferenceAnalysisId();
                })));
            }
            List<UUID> ids = new ArrayList<>();
            for (Future<UUID> future : futures) {
                ids.add(future.get(15, TimeUnit.SECONDS));
            }
            return ids;
        }
    }
}
