package com.java.bukae.project.runtime;

import com.java.bukae.config.JpaConfig;
import com.java.bukae.observability.service.ProductEventRecorder;
import com.java.bukae.project.dto.internal.request.ProjectFailureRecordRequest;
import com.java.bukae.project.entity.*;
import com.java.bukae.project.repository.*;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.credit.CreditEvent;
import com.java.bukae.user.entity.credit.CreditEventStatus;
import com.java.bukae.user.entity.credit.CreditEventType;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.credit.CreditEventRepository;
import com.java.bukae.user.repository.credit.CreditHistoryRepository;
import com.java.bukae.user.repository.credit.UserCreditRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.billing.CreditPolicyCatalogV1;
import com.java.bukae.user.service.credit.*;
import com.java.bukae.user.service.subscription.SubscriptionPeriodUsageFence;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

@Tag("postgres")
@DataJpaTest
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({
        JpaConfig.class,
        CreditPolicyCatalogV1.class,
        BetaCreditGrantService.class,
        CreditGrantService.class,
        CreditReservationService.class,
        CreditLedgerService.class,
        SubscriptionPeriodUsageFence.class,
        AccountLifecycleFence.class
})
class ProjectRuntimeFailurePostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    @DynamicPropertySource
    static void registerPostgresProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", POSTGRES::getDriverClassName);
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create");
        registry.add("spring.flyway.enabled", () -> "false");
    }

    @Autowired private UserRepository userRepository;
    @Autowired private ProjectRepository projectRepository;
    @Autowired private ProjectViewRepository projectViewRepository;
    @Autowired private ProjectEventRepository projectEventRepository;
    @Autowired private ProjectRuntimeCallbackReceiptRepository callbackReceiptRepository;
    @Autowired private BenchmarkSubmissionRepository benchmarkSubmissionRepository;
    @Autowired private CreditEventRepository creditEventRepository;
    @Autowired private CreditHistoryRepository creditHistoryRepository;
    @Autowired private UserCreditRepository userCreditRepository;
    @Autowired private BetaCreditGrantService betaCreditGrantService;
    @Autowired private CreditLedgerService creditLedgerService;
    @Autowired private AccountLifecycleFence lifecycleFence;
    @Autowired private PlatformTransactionManager transactionManager;

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void missingReservation_shouldCommitFailedProjectionOnceWithoutRefundRows() {
        User user = createUser();
        Project project = createProject(user.getId());
        BenchmarkSubmission submission = createSubmission(project.getProjectId());
        ProjectRuntimeInternalService runtime = runtimeService();

        recordFailure(runtime, project.getProjectId());
        recordFailure(runtime, project.getProjectId());

        assertThat(projectRepository.findById(project.getProjectId()).orElseThrow().getStatus())
                .isEqualTo(ProjectStatus.FAILED);
        assertThat(benchmarkSubmissionRepository.findById(submission.getBenchmarkSubmissionId()).orElseThrow().getStatus())
                .isEqualTo(BenchmarkSubmissionStatus.FAILED);
        assertThat(projectEventRepository.findByProjectIdOrderByCreatedAtDesc(project.getProjectId()))
                .filteredOn(event -> event.getEventType() == ProjectEventType.BENCHMARK_ANALYSIS_FAILED)
                .hasSize(1);
        assertThat(callbackReceiptRepository.findAll())
                .filteredOn(receipt -> receipt.getProjectId().equals(project.getProjectId()))
                .hasSize(1);
        assertThat(creditEventRepository.countByUserIdAndEventType(user.getId(), CreditEventType.SYSTEM_REFUND))
                .isZero();
        assertThat(creditEventRepository.findByReferenceIdAndEventType(
                submission.getBenchmarkSubmissionId(), CreditEventType.RESERVATION)).isEmpty();
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void existingReservation_shouldReleaseOnceAndDuplicateDeliveryShouldRemainIdempotent() {
        User user = createUser();
        Project project = createProject(user.getId());
        BenchmarkSubmission submission = createSubmission(project.getProjectId());
        CreditEvent reservation = creditLedgerService.reserve(
                user.getId(),
                25L,
                "reservation:" + submission.getBenchmarkSubmissionId(),
                submission.getBenchmarkSubmissionId(),
                "benchmark analysis");
        ProjectRuntimeInternalService runtime = runtimeService();

        recordFailure(runtime, project.getProjectId());
        recordFailure(runtime, project.getProjectId());

        CreditEvent settled = creditEventRepository.findById(reservation.getEventId()).orElseThrow();
        assertThat(settled.getStatus()).isEqualTo(CreditEventStatus.SETTLED);
        assertThat(settled.getCommittedAmount()).isZero();
        assertThat(settled.getReleasedAmount()).isEqualTo(25L);
        assertThat(projectEventRepository.findByProjectIdOrderByCreatedAtDesc(project.getProjectId()))
                .filteredOn(event -> event.getEventType() == ProjectEventType.BENCHMARK_ANALYSIS_FAILED)
                .hasSize(1);
        assertThat(callbackReceiptRepository.findAll())
                .filteredOn(receipt -> receipt.getProjectId().equals(project.getProjectId()))
                .hasSize(1);
        assertThat(creditEventRepository.countByUserIdAndEventType(user.getId(), CreditEventType.RESERVATION))
                .isEqualTo(1L);
    }

    private void recordFailure(ProjectRuntimeInternalService runtime, UUID projectId) {
        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                runtime.recordProjectFailure(projectId, benchmarkFailureRequest()));
    }

    private ProjectRuntimeInternalService runtimeService() {
        CreditCostPolicy creditCostPolicy = mock(CreditCostPolicy.class);
        CreditService creditService = new CreditService(
                userCreditRepository,
                creditHistoryRepository,
                creditCostPolicy,
                betaCreditGrantService,
                creditLedgerService,
                mock(CreditAccountQueryService.class));
        BenchmarkSubmissionRepository runtimeSubmissionRepository = mock(BenchmarkSubmissionRepository.class);
        given(runtimeSubmissionRepository.findLatestByProjectIdForUpdate(any(UUID.class)))
                .willAnswer(invocation -> benchmarkSubmissionRepository.findTopByProjectIdOrderBySubmittedAtDesc(
                        invocation.getArgument(0)));
        given(runtimeSubmissionRepository.save(any(BenchmarkSubmission.class)))
                .willAnswer(invocation -> benchmarkSubmissionRepository.save(invocation.getArgument(0)));
        return new ProjectRuntimeInternalService(
                projectRepository,
                projectViewRepository,
                projectEventRepository,
                callbackReceiptRepository,
                runtimeSubmissionRepository,
                mock(BenchmarkAnalysisRepository.class),
                mock(BenchmarkAnalysisViewRepository.class),
                mock(BenchmarkTranscriptUnitTraceRepository.class),
                mock(IntakeSubmissionRepository.class),
                mock(ProductFactSheetRepository.class),
                mock(PlanningSessionRepository.class),
                mock(PlanningMessageRepository.class),
                mock(PlanningViewRepository.class),
                mock(BriefVersionRepository.class),
                mock(BriefViewRepository.class),
                mock(GenerationRequestRepository.class),
                mock(GeneratedArtifactRepository.class),
                mock(GenerationViewRepository.class),
                mock(ReferenceTemplatePreparationRepository.class),
                mock(BenchmarkExecutionContextAssembler.class),
                mock(PlanningExecutionContextAssembler.class),
                mock(GenerationExecutionContextAssembler.class),
                mock(ProductEventRecorder.class),
                creditService,
                creditCostPolicy,
                lifecycleFence
        );
    }

    private User createUser() {
        String suffix = UUID.randomUUID().toString();
        return userRepository.saveAndFlush(User.builder()
                .email("runtime-failure-" + suffix + "@test.local")
                .name("Runtime Failure Test")
                .provider("test")
                .providerId(suffix)
                .build());
    }

    private Project createProject(UUID userId) {
        Project project = Project.create(userId, "failure projection");
        project.updateStatus(ProjectStatus.BENCHMARK_ANALYZING, ProjectCurrentStep.BENCHMARK_ANALYSIS);
        return projectRepository.saveAndFlush(project);
    }

    private BenchmarkSubmission createSubmission(UUID projectId) {
        return benchmarkSubmissionRepository.saveAndFlush(BenchmarkSubmission.create(
                projectId,
                "https://example.com/video",
                "https://example.com/video",
                BenchmarkPlatformType.YOUTUBE));
    }

    private ProjectFailureRecordRequest benchmarkFailureRequest() {
        return new ProjectFailureRecordRequest(
                "submitBenchmark",
                "handle_benchmark_submission",
                "scene_summary",
                "benchmark_quality_failed",
                "분석 생성에 실패했습니다.",
                false,
                "다시 시도해 주세요.",
                "benchmark",
                "2026-05-18T22:28:57.113+09:00",
                "benchmark_quality_failed",
                "scene summary failed",
                null,
                null,
                null,
                null
        );
    }
}
