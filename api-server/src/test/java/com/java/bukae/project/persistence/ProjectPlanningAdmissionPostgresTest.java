package com.java.bukae.project.persistence;

import com.java.bukae.config.JpaConfig;
import com.java.bukae.observability.service.ProductEventRecorder;
import com.java.bukae.project.dto.internal.request.BenchmarkAnalysisCompleteRequest;
import com.java.bukae.project.dto.internal.request.PlanningResultUpsertRequest;
import com.java.bukae.project.dto.internal.request.ProjectFailureRecordRequest;
import com.java.bukae.project.dto.internal.request.ReferenceTemplatePreparationCompleteRequest;
import com.java.bukae.project.entity.BenchmarkAnalysis;
import com.java.bukae.project.entity.BenchmarkAnalysisStatus;
import com.java.bukae.project.entity.BenchmarkPlatformType;
import com.java.bukae.project.entity.BenchmarkSubmission;
import com.java.bukae.project.entity.BenchmarkSubmissionStatus;
import com.java.bukae.project.entity.ContentCategory;
import com.java.bukae.project.entity.IntakeSubmission;
import com.java.bukae.project.entity.ProductFactSheet;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectCurrentStep;
import com.java.bukae.project.entity.ProjectStatus;
import com.java.bukae.project.entity.PlanningSession;
import com.java.bukae.project.entity.PlanningStatus;
import com.java.bukae.project.entity.ReferenceTemplatePreparation;
import com.java.bukae.project.entity.ReferenceTemplatePreparationStatus;
import com.java.bukae.project.repository.BenchmarkAnalysisRepository;
import com.java.bukae.project.repository.BenchmarkSubmissionRepository;
import com.java.bukae.project.repository.IntakeSubmissionRepository;
import com.java.bukae.project.repository.PlanningSessionRepository;
import com.java.bukae.project.repository.ProductFactSheetRepository;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ReferenceTemplatePreparationRepository;
import com.java.bukae.project.runtime.ProjectRuntimeInternalService;
import com.java.bukae.project.service.ProjectRetentionGuard;
import com.java.bukae.project.service.ProjectRetentionSnapshotService;
import com.java.bukae.user.entity.account.Role;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.plan.PlanResourceGrant;
import com.java.bukae.user.entity.plan.PlanResourceType;
import com.java.bukae.user.entity.plan.PlanOperationStatus;
import com.java.bukae.user.entity.plan.PlanOperationType;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.plan.PlanOperationRepository;
import com.java.bukae.user.repository.plan.PlanResourceGrantRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.plan.PlanAccessService;
import com.java.bukae.user.service.subscription.CurrentSubscriptionState;
import com.java.bukae.user.service.subscription.CurrentSubscriptionStateService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

@Tag("postgres")
@DataJpaTest
@ActiveProfiles("test")
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({
        JpaConfig.class,
        AccountLifecycleFence.class,
        PlanAccessService.class,
        ProjectRuntimeInternalService.class,
        com.java.bukae.project.workflow.ProjectWorkflowOutboxService.class
})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Timeout(value = 20, unit = TimeUnit.SECONDS)
class ProjectPlanningAdmissionPostgresTest {
    private static final Instant NOW = Instant.parse("2026-09-15T03:00:00Z");

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", POSTGRES::getDriverClassName);
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create");
        registry.add("spring.flyway.enabled", () -> "false");
    }

    @Autowired ProjectRuntimeInternalService runtime;
    @Autowired UserRepository users;
    @Autowired ProjectRepository projects;
    @Autowired BenchmarkAnalysisRepository benchmarkAnalyses;
    @Autowired BenchmarkSubmissionRepository benchmarkSubmissions;
    @Autowired IntakeSubmissionRepository intakeSubmissions;
    @Autowired ProductFactSheetRepository factSheets;
    @Autowired PlanningSessionRepository planningSessions;
    @Autowired ReferenceTemplatePreparationRepository preparations;
    @Autowired PlanResourceGrantRepository grants;
    @Autowired PlanOperationRepository operations;
    @Autowired PlanAccessService planAccess;
    @Autowired com.java.bukae.project.workflow.ProjectWorkflowOutboxService retiredOutbox;
    @Autowired com.java.bukae.project.repository.ProjectWorkflowOutboxRepository outboxes;

    @MockitoBean CurrentSubscriptionStateService subscriptionStateService;
    @MockitoBean Clock applicationClock;
    @MockitoBean ProductEventRecorder productEventRecorder;
    @MockitoBean ProjectRetentionSnapshotService projectRetentionSnapshotService;
    @MockitoBean ProjectRetentionGuard projectRetentionGuard;

    private UUID projectId;

    @BeforeEach
    void setUp() {
        User user = users.saveAndFlush(User.builder()
                .email(UUID.randomUUID() + "@example.com")
                .name("planning-admission-test")
                .provider("test")
                .providerId(UUID.randomUUID().toString())
                .roles(Set.of(Role.USER))
                .betaTrialEligible(true)
                .build());
        Project project = Project.create(user.getId(), "동시 planning context");
        project.updateStatus(ProjectStatus.PLANNING_IN_PROGRESS, ProjectCurrentStep.PLANNING);
        project = projects.saveAndFlush(project);
        projectId = project.getProjectId();

        BenchmarkAnalysis analysis = benchmarkAnalyses.saveAndFlush(BenchmarkAnalysis.builder()
                .benchmarkAnalysisId(UUID.randomUUID())
                .projectId(projectId)
                .analysisVersion("test.v1")
                .status(BenchmarkAnalysisStatus.COMPLETED)
                .videoTypeGuess(ContentCategory.PRODUCT_PROMOTION)
                .benchmarkProfile(Map.of())
                .benchmarkDna(Map.of())
                .riskReport(Map.of())
                .analysisRawPayload(Map.of())
                .completedAt(LocalDateTime.now())
                .build());
        IntakeSubmission intake = intakeSubmissions.saveAndFlush(IntakeSubmission.create(
                projectId, ContentCategory.PRODUCT_PROMOTION, 1, Map.of(), Map.of()));
        factSheets.saveAndFlush(ProductFactSheet.create(
                projectId, intake.getIntakeSubmissionId(), ContentCategory.PRODUCT_PROMOTION, Map.of()));
        grants.saveAndFlush(PlanResourceGrant.builder()
                .userId(user.getId())
                .resourceType(PlanResourceType.PROJECT)
                .resourceId(projectId)
                .sourceSubscriptionId(UUID.randomUUID())
                .grantedAt(LocalDateTime.now())
                .build());

        given(applicationClock.instant()).willReturn(NOW);
        given(subscriptionStateService.state(any(UUID.class), any(LocalDateTime.class)))
                .willReturn(CurrentSubscriptionState.BETA);
        given(projectRetentionGuard.allowRuntimeWrite(any(Project.class))).willReturn(true);
    }

    @Test
    void dispatchedLegacyWorkSettlesPlanAndRemovesWithdrawalBlockerIdempotently() {
        UUID userId = projectUserId();
        var operation = operations.saveAndFlush(com.java.bukae.user.entity.plan.PlanOperation.builder()
                .operationId(UUID.randomUUID()).userId(userId).operationType(PlanOperationType.PROJECT_START)
                .resourceType(PlanResourceType.PROJECT).resourceId(projectId).status(PlanOperationStatus.IN_FLIGHT)
                .accessBasis(com.java.bukae.user.entity.plan.PlanAccessBasis.PRO)
                .admittedAt(LocalDateTime.now()).build());
        var outbox = com.java.bukae.project.entity.ProjectWorkflowOutbox.pending(projectId,
                com.java.bukae.project.entity.ProjectWorkflowOutboxSignalType.START_PROJECT, UUID.randomUUID().toString(), Map.of());
        outbox.markDispatching(); outbox.markDispatched(); outboxes.saveAndFlush(outbox);
        assertThat(planAccess.hasInFlight(userId)).isTrue();
        retiredOutbox.dispatchDueOutbox();
        var completedAt = operations.findByOperationId(operation.getOperationId()).orElseThrow().getCompletedAt();
        assertThat(planAccess.hasInFlight(userId)).isFalse();
        assertThat(outboxes.existsDispatchingByUserId(userId)).isFalse();
        assertThat(projects.findById(projectId).orElseThrow().getStatus()).isEqualTo(ProjectStatus.FAILED);
        assertThat(outboxes.findById(outbox.getOutboxId()).orElseThrow().getStatus())
                .isEqualTo(com.java.bukae.project.entity.ProjectWorkflowOutboxStatus.DISPATCHED);
        retiredOutbox.dispatchDueOutbox();
        assertThat(operations.findByOperationId(operation.getOperationId()).orElseThrow().getCompletedAt()).isEqualTo(completedAt);
    }

    @Test
    void retirementRepositoryQueriesExcludeCurrentReferenceAndIdeationWork() {
        UUID userId = projectUserId();
        for (var resource : List.of(PlanResourceType.REFERENCE_ANALYSIS, PlanResourceType.IDEATION)) {
            operations.saveAndFlush(com.java.bukae.user.entity.plan.PlanOperation.builder()
                    .operationId(UUID.randomUUID()).userId(userId).operationType(PlanOperationType.PROJECT_START)
                    .resourceType(resource).resourceId(projectId).status(PlanOperationStatus.IN_FLIGHT)
                    .accessBasis(com.java.bukae.user.entity.plan.PlanAccessBasis.PRO)
                    .admittedAt(LocalDateTime.now()).build());
        }
        retiredOutbox.dispatchDueOutbox();
        assertThat(operations.findByUserIdAndResourceTypeAndResourceIdAndStatus(userId,
                PlanResourceType.PROJECT, projectId, PlanOperationStatus.IN_FLIGHT)).isEmpty();
        for (var resource : List.of(PlanResourceType.REFERENCE_ANALYSIS, PlanResourceType.IDEATION)) {
            assertThat(operations.findByUserIdAndResourceTypeAndResourceIdAndStatus(userId,
                    resource, projectId, PlanOperationStatus.IN_FLIGHT)).hasSize(1);
        }
    }

    @Test
    void retiredPlanningContextNeverAdmitsOrCreatesSession() {
        long sessions = planningSessions.count(), operationCount = operations.count();
        assertRetired(() -> runtime.getPlanningExecutionContext(projectId));
        assertThat(planningSessions.count()).isEqualTo(sessions);
        assertThat(operations.count()).isEqualTo(operationCount);
    }

    @Test
    void planningTerminalWinnerCannotBeReversedByLateCallback() {
        PlanningSession initial = planningSessions.saveAndFlush(PlanningSession.create(projectId, "stored"));
        UUID succeededId = initial.getPlanningSessionId();
        planAccess.admit(projectUserId(), PlanOperationType.PLANNING, succeededId,
                PlanResourceType.PROJECT, projectId, true);
        PlanningSession succeeded = planningSessions.findById(succeededId).orElseThrow();
        succeeded.updateStatus(PlanningStatus.READY_FOR_APPROVAL);
        planningSessions.saveAndFlush(succeeded);
        planAccess.complete(projectUserId(), succeededId);

        runtime.recordProjectFailure(projectId, planningFailure(succeeded));
        assertRetired(() -> runtime.upsertPlanningResult(projectId, planningResult(succeeded)));

        assertThat(planningSessions.findById(succeededId).orElseThrow().getStatus())
                .isEqualTo(PlanningStatus.READY_FOR_APPROVAL);
        assertThat(operations.findByOperationId(succeededId).orElseThrow().getStatus())
                .isEqualTo(PlanOperationStatus.SUCCEEDED);

        PlanningSession failed = planningSessions.saveAndFlush(PlanningSession.create(projectId, "retry"));
        planAccess.admit(projectUserId(), PlanOperationType.PLANNING, failed.getPlanningSessionId(),
                PlanResourceType.PROJECT, projectId, true);
        failed.updateStatus(PlanningStatus.FAILED);
        planningSessions.saveAndFlush(failed);
        planAccess.fail(projectUserId(), failed.getPlanningSessionId());

        assertRetired(() -> runtime.upsertPlanningResult(projectId, planningResult(failed)));

        assertThat(planningSessions.findById(failed.getPlanningSessionId()).orElseThrow().getStatus())
                .isEqualTo(PlanningStatus.FAILED);
        assertThat(operations.findByOperationId(failed.getPlanningSessionId()).orElseThrow().getStatus())
                .isEqualTo(PlanOperationStatus.FAILED);
    }

    @Test
    void referenceTemplateTerminalWinnerCannotBeReversedByLateCallback() {
        UUID userId = projectUserId();
        UUID benchmarkAnalysisId = benchmarkAnalyses.findTopByProjectIdAndStatusOrderByCompletedAtDesc(
                projectId, BenchmarkAnalysisStatus.COMPLETED).orElseThrow().getBenchmarkAnalysisId();
        ReferenceTemplatePreparation succeeded = ReferenceTemplatePreparation.create(
                projectId, benchmarkAnalysisId, Map.of());
        planAccess.admit(userId, PlanOperationType.REFERENCE_TEMPLATE, succeeded.getPreparationId(),
                PlanResourceType.PROJECT, projectId, true);
        succeeded.complete(Map.of("winner", "success"));
        preparations.saveAndFlush(succeeded);
        planAccess.complete(userId, succeeded.getPreparationId());

        runtime.recordProjectFailure(projectId, preparationFailure(succeeded.getPreparationId()));

        ReferenceTemplatePreparation preserved = preparations.findById(succeeded.getPreparationId()).orElseThrow();
        assertThat(preserved.getStatus()).isEqualTo(ReferenceTemplatePreparationStatus.COMPLETED);
        assertThat(preserved.getResultPayload()).containsEntry("winner", "success");

        ReferenceTemplatePreparation failed = ReferenceTemplatePreparation.create(projectId, benchmarkAnalysisId, Map.of());
        planAccess.admit(userId, PlanOperationType.REFERENCE_TEMPLATE, failed.getPreparationId(),
                PlanResourceType.PROJECT, projectId, true);
        failed.markFailed("winner", "failed");
        preparations.saveAndFlush(failed);
        planAccess.fail(userId, failed.getPreparationId());

        assertRetired(() -> runtime.completeReferenceTemplatePreparation(projectId, failed.getPreparationId(), templateSuccess()));

        assertThat(preparations.findById(failed.getPreparationId()).orElseThrow().getStatus())
                .isEqualTo(ReferenceTemplatePreparationStatus.FAILED);
    }

    @Test
    void benchmarkTerminalWinnerCannotBeReversedByLateCallback() {
        BenchmarkSubmission succeeded = BenchmarkSubmission.create(
                projectId, "https://example.com/success", "https://example.com/success", BenchmarkPlatformType.YOUTUBE);
        succeeded.updateStatus(BenchmarkSubmissionStatus.COMPLETED);
        benchmarkSubmissions.saveAndFlush(succeeded);

        runtime.recordProjectFailure(projectId, benchmarkFailure(succeeded.getBenchmarkSubmissionId()));

        assertThat(benchmarkSubmissions.findById(succeeded.getBenchmarkSubmissionId()).orElseThrow().getStatus())
                .isEqualTo(BenchmarkSubmissionStatus.COMPLETED);

        BenchmarkSubmission failed = BenchmarkSubmission.create(
                projectId, "https://example.com/failed", "https://example.com/failed", BenchmarkPlatformType.YOUTUBE);
        failed.markFailed("winner", "failed", Map.of());
        benchmarkSubmissions.saveAndFlush(failed);

        assertRetired(() -> runtime.completeBenchmarkAnalysis(projectId, benchmarkSuccess(failed.getBenchmarkSubmissionId())));

        assertThat(benchmarkSubmissions.findById(failed.getBenchmarkSubmissionId()).orElseThrow().getStatus())
                .isEqualTo(BenchmarkSubmissionStatus.FAILED);
    }

    private void assertRetired(org.assertj.core.api.ThrowableAssert.ThrowingCallable action) {
        org.assertj.core.api.Assertions.assertThatThrownBy(action)
                .isInstanceOfSatisfying(com.java.bukae.exception.BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(com.java.bukae.exception.ErrorCode.PROJECT_EXECUTION_RETIRED));
    }

    private UUID projectUserId() {
        return projects.findById(projectId).orElseThrow().getUserId();
    }

    private ProjectFailureRecordRequest planningFailure(PlanningSession session) {
        return new ProjectFailureRecordRequest(
                "submitIntake", "handle_intake_submission", "planning", "late_failure",
                "late failure", false, "retry", "planning", "2026-09-15T12:00:00",
                "late_failure", "late failure", session.getPlanningSessionId(),
                session.getActiveAttemptId(), null
        );
    }

    private PlanningResultUpsertRequest planningResult(PlanningSession session) {
        return new PlanningResultUpsertRequest(
                session.getPlanningSessionId(), session.getActiveAttemptId(), "pt1_fast", "WAITING_FOR_USER",
                "late success", List.of(), List.of(), List.of(), Map.of(), Map.of(), "Brief",
                Map.of(), Map.of(), Map.of(), "late", false, "temporal_planning", "late"
        );
    }

    private ProjectFailureRecordRequest preparationFailure(UUID preparationId) {
        return new ProjectFailureRecordRequest(
                "prepare", "handle_prepare", "preparation", "late_failure", "late failure",
                false, "retry", "reference_template_preparation", "2026-09-15T12:00:00",
                "late_failure", "late failure", null, null, null, preparationId
        );
    }

    private ReferenceTemplatePreparationCompleteRequest templateSuccess() {
        return new ReferenceTemplatePreparationCompleteRequest(
                Map.of(), List.of(), List.of(), List.of(), List.of(), List.of(), Map.of(), Map.of());
    }

    private ProjectFailureRecordRequest benchmarkFailure(UUID submissionId) {
        return new ProjectFailureRecordRequest(
                "benchmark", "handle_benchmark", "analysis", "late_failure", "late failure",
                false, "retry", "benchmark", "2026-09-15T12:00:00", "late_failure",
                "late failure", null, null, null, null, submissionId
        );
    }

    private BenchmarkAnalysisCompleteRequest benchmarkSuccess(UUID submissionId) {
        return new BenchmarkAnalysisCompleteRequest(
                submissionId, "test.v1", "PRODUCT_PROMOTION", "hook", "fast", "subtitle",
                "narration", "structure", "audience", List.of(), List.of(), Map.of(), Map.of(), Map.of(), Map.of());
    }
}
