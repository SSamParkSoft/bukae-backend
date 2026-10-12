package com.java.bukae.project.persistence;

import com.java.bukae.config.JpaConfig;
import com.java.bukae.observability.entity.AiObservabilityEvent;
import com.java.bukae.observability.entity.AuditEvent;
import com.java.bukae.observability.entity.ProductEvent;
import com.java.bukae.observability.repository.AiObservabilityEventRepository;
import com.java.bukae.observability.repository.AuditEventRepository;
import com.java.bukae.observability.repository.ProductEventRepository;
import com.java.bukae.project.entity.BenchmarkAnalysis;
import com.java.bukae.project.entity.BenchmarkAnalysisStatus;
import com.java.bukae.project.entity.BenchmarkAnalysisView;
import com.java.bukae.project.entity.BenchmarkPlatformType;
import com.java.bukae.project.entity.BenchmarkSubmission;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectPlatformType;
import com.java.bukae.project.entity.ProjectCurrentStep;
import com.java.bukae.project.entity.ProjectRetentionPlan;
import com.java.bukae.project.entity.ProjectStatus;
import com.java.bukae.project.entity.ProjectCommandReservation;
import com.java.bukae.project.entity.ProjectRuntimeCallbackReceipt;
import com.java.bukae.project.entity.ProjectWorkflowOutbox;
import com.java.bukae.project.entity.ProjectWorkflowOutboxSignalType;
import com.java.bukae.project.repository.BenchmarkAnalysisRepository;
import com.java.bukae.project.repository.BenchmarkAnalysisViewRepository;
import com.java.bukae.project.repository.BenchmarkSubmissionRepository;
import com.java.bukae.project.repository.ProjectCommandReservationRepository;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ProjectRuntimeCallbackReceiptRepository;
import com.java.bukae.project.repository.ProjectWorkflowOutboxRepository;
import com.java.bukae.user.entity.auth.RefreshToken;
import com.java.bukae.user.repository.auth.RefreshTokenRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("postgres")
@DataJpaTest
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(JpaConfig.class)
class PostgresPersistenceSmokeTest {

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

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Autowired
    private ProjectWorkflowOutboxRepository projectWorkflowOutboxRepository;

    @Autowired
    private ProjectCommandReservationRepository projectCommandReservationRepository;

    @Autowired
    private ProjectRuntimeCallbackReceiptRepository projectRuntimeCallbackReceiptRepository;

    @Autowired
    private BenchmarkAnalysisRepository benchmarkAnalysisRepository;

    @Autowired
    private BenchmarkAnalysisViewRepository benchmarkAnalysisViewRepository;

    @Autowired
    private BenchmarkSubmissionRepository benchmarkSubmissionRepository;

    @Autowired
    private ProjectRepository projectRepository;

    @Autowired
    private ProductEventRepository productEventRepository;

    @Autowired
    private AiObservabilityEventRepository aiObservabilityEventRepository;

    @Autowired
    private AuditEventRepository auditEventRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private org.springframework.transaction.PlatformTransactionManager transactionManager;

    @Test
    @org.springframework.transaction.annotation.Transactional(
            propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void persistenceStatementUsesSpringTransactionBudgetBeforeNetworkTimeout() {
        var transaction = new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        transaction.setTimeout(1);
        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
            new PersistenceTimeBudget(entityManager).apply();
            entityManager.createNativeQuery("select pg_sleep(10)").getSingleResult();
        })).isInstanceOf(jakarta.persistence.QueryTimeoutException.class);

        Integer result = transaction.execute(status ->
                ((Number) entityManager.createNativeQuery("select 1").getSingleResult()).intValue());
        assertThat(result).isEqualTo(1);
    }

    @Test
    void projectHistoryQuery_shouldFilterAllowedPlatformsAndUseStableRetentionSort() {
        UUID userId = UUID.randomUUID();
        LocalDateTime oldestStartedAt = LocalDateTime.of(2026, 7, 1, 10, 0);
        LocalDateTime newestStartedAt = oldestStartedAt.plusDays(1);
        Project oldest = completedHistoryProject(userId, "oldest", BenchmarkPlatformType.YOUTUBE, oldestStartedAt);
        Project newest = completedHistoryProject(userId, "newest", BenchmarkPlatformType.TIKTOK, newestStartedAt);
        completedHistoryProject(userId, "unsupported", BenchmarkPlatformType.OTHER, newestStartedAt.plusDays(1));

        entityManager.clear();

        assertThat(projectRepository.findCompletedHistory(
                userId, null, "NEWEST", false, LocalDateTime.of(2026, 7, 26, 10, 0), PageRequest.of(0, 10))
        ).extracting(Project::getProjectId).containsExactly(newest.getProjectId(), oldest.getProjectId());
        assertThat(projectRepository.findCompletedHistory(
                userId, "YOUTUBE", "OLDEST", false, LocalDateTime.of(2026, 7, 26, 10, 0), PageRequest.of(0, 10))
        ).extracting(Project::getProjectId).containsExactly(oldest.getProjectId());
    }

    private Project completedHistoryProject(
            UUID userId,
            String title,
            BenchmarkPlatformType platform,
            LocalDateTime startedAt
    ) {
        Project project = Project.create(userId, title);
        project.updateStatus(ProjectStatus.COMPLETED, ProjectCurrentStep.RESULT);
        BenchmarkSubmission submission = benchmarkSubmissionRepository.saveAndFlush(BenchmarkSubmission.create(
                project.getProjectId(),
                "https://example.com/" + title,
                "https://example.com/" + title,
                platform
        ));
        UUID analysisId = UUID.randomUUID();
        benchmarkAnalysisRepository.saveAndFlush(BenchmarkAnalysis.builder()
                .benchmarkAnalysisId(analysisId)
                .projectId(project.getProjectId())
                .benchmarkSubmissionId(submission.getBenchmarkSubmissionId())
                .analysisVersion("history.test")
                .status(BenchmarkAnalysisStatus.COMPLETED)
                .benchmarkProfile(Map.of())
                .benchmarkDna(Map.of())
                .riskReport(Map.of())
                .completedAt(startedAt)
                .build());
        if (platform == BenchmarkPlatformType.INSTAGRAM
                || platform == BenchmarkPlatformType.YOUTUBE
                || platform == BenchmarkPlatformType.TIKTOK) {
            ProjectPlatformType snapshotPlatform = ProjectPlatformType.valueOf(platform.name());
            project.capturePlatformSnapshot(snapshotPlatform);
            project.captureRetentionSnapshot(
                    analysisId, snapshotPlatform, analysisId, ProjectRetentionPlan.BETA,
                    startedAt, startedAt.plusDays(30));
        }
        return projectRepository.saveAndFlush(project);
    }

    @Test
    void benchmarkEditPace_shouldRoundTripDescriptionsLongerThanFiftyCharacters() {
        UUID projectId = UUID.randomUUID();
        String editPace = "빠른 도입 뒤 장면 전환 속도를 점진적으로 늦추고 핵심 설명 구간에서는 충분한 호흡을 확보하는 편집 리듬";
        BenchmarkAnalysis analysis = BenchmarkAnalysis.builder()
                .benchmarkAnalysisId(UUID.randomUUID())
                .projectId(projectId)
                .analysisVersion("temporal.benchmark.v3")
                .status(BenchmarkAnalysisStatus.COMPLETED)
                .editPace(editPace)
                .benchmarkProfile(Map.of())
                .benchmarkDna(Map.of())
                .riskReport(Map.of())
                .completedAt(LocalDateTime.now())
                .build();
        benchmarkAnalysisRepository.saveAndFlush(analysis);

        BenchmarkAnalysisView analysisView = BenchmarkAnalysisView.create(projectId);
        analysisView.update(analysis);
        benchmarkAnalysisViewRepository.saveAndFlush(analysisView);
        entityManager.clear();

        assertThat(benchmarkAnalysisRepository.findById(analysis.getBenchmarkAnalysisId()).orElseThrow().getEditPace())
                .isEqualTo(editPace);
        assertThat(benchmarkAnalysisViewRepository.findById(projectId).orElseThrow().getEditPace())
                .isEqualTo(editPace);
    }

    @Test
    void refreshToken_shouldRoundTripUuidColumnsAndSupportPessimisticLookup() {
        UUID userId = UUID.randomUUID();
        UUID familyId = UUID.randomUUID();
        RefreshToken token = RefreshToken.issue(
                userId,
                "hash-" + UUID.randomUUID(),
                familyId,
                LocalDateTime.now().plusDays(7),
                "ua-hash",
                "ip-hash"
        );
        refreshTokenRepository.saveAndFlush(token);
        entityManager.clear();

        RefreshToken locked = refreshTokenRepository.findByTokenHashForUpdate(token.getTokenHash())
                .orElseThrow();

        assertThat(locked.getUserId()).isEqualTo(userId);
        assertThat(locked.getFamilyId()).isEqualTo(familyId);

        LocalDateTime revokedAt = postgresTimestamp(LocalDateTime.now());
        int revokedCount = refreshTokenRepository.revokeFamily(familyId, revokedAt);
        refreshTokenRepository.flush();
        entityManager.clear();

        assertThat(revokedCount).isEqualTo(1);
        assertThat(refreshTokenRepository.findByTokenHash(token.getTokenHash()).orElseThrow().getRevokedAt())
                .isEqualTo(revokedAt);
    }

    @Test
    void workflowOutbox_shouldRoundTripJsonbAndEnforceDedupeKey() {
        UUID projectId = UUID.randomUUID();
        String dedupeKey = "project:" + projectId + ":submitBenchmark";
        ProjectWorkflowOutbox outbox = ProjectWorkflowOutbox.pending(
                projectId,
                ProjectWorkflowOutboxSignalType.SUBMIT_BENCHMARK,
                dedupeKey,
                Map.of(
                        "projectId", projectId.toString(),
                        "payload", Map.of("stage", "queued", "percent", 0)
                )
        );
        projectWorkflowOutboxRepository.saveAndFlush(outbox);
        entityManager.clear();

        ProjectWorkflowOutbox locked = projectWorkflowOutboxRepository.findByIdForUpdate(outbox.getOutboxId())
                .orElseThrow();
        Map<?, ?> nestedPayload = (Map<?, ?>) locked.getPayload().get("payload");

        assertThat(locked.getProjectId()).isEqualTo(projectId);
        assertThat(locked.getDedupeKey()).isEqualTo(dedupeKey);
        assertThat(nestedPayload.get("stage")).isEqualTo("queued");

        ProjectWorkflowOutbox duplicate = ProjectWorkflowOutbox.pending(
                projectId,
                ProjectWorkflowOutboxSignalType.SUBMIT_BENCHMARK,
                dedupeKey,
                Map.of("projectId", projectId.toString())
        );

        assertThatThrownBy(() -> projectWorkflowOutboxRepository.saveAndFlush(duplicate))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void projectCommandReservation_shouldEnforceCommandKey() {
        UUID projectId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        String commandKey = "submit_intake:" + projectId + ":abcdef";
        ProjectCommandReservation reservation = ProjectCommandReservation.reserve(
                projectId,
                userId,
                "submit_intake",
                commandKey,
                "digest",
                LocalDateTime.now().plusMinutes(5)
        );
        projectCommandReservationRepository.saveAndFlush(reservation);
        entityManager.clear();

        assertThat(projectCommandReservationRepository.existsByCommandKey(commandKey)).isTrue();

        ProjectCommandReservation duplicate = ProjectCommandReservation.reserve(
                projectId,
                userId,
                "submit_intake",
                commandKey,
                "digest",
                LocalDateTime.now().plusMinutes(5)
        );

        assertThatThrownBy(() -> projectCommandReservationRepository.saveAndFlush(duplicate))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void runtimeCallbackReceipt_shouldEnforceIdempotencyKey() {
        UUID projectId = UUID.randomUUID();
        String idempotencyKey = "benchmark_complete:" + UUID.randomUUID();
        ProjectRuntimeCallbackReceipt receipt = ProjectRuntimeCallbackReceipt.received(
                projectId,
                "benchmark_complete",
                idempotencyKey,
                "payload-digest",
                Map.of("benchmarkSubmissionId", UUID.randomUUID().toString())
        );
        projectRuntimeCallbackReceiptRepository.saveAndFlush(receipt);
        entityManager.clear();

        assertThat(projectRuntimeCallbackReceiptRepository.existsByIdempotencyKey(idempotencyKey)).isTrue();

        ProjectRuntimeCallbackReceipt duplicate = ProjectRuntimeCallbackReceipt.received(
                projectId,
                "benchmark_complete",
                idempotencyKey,
                "payload-digest",
                Map.of("benchmarkSubmissionId", UUID.randomUUID().toString())
        );

        assertThatThrownBy(() -> projectRuntimeCallbackReceiptRepository.saveAndFlush(duplicate))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void observabilityEvents_shouldRoundTripJsonbAndEnforceAiIdempotencyKey() {
        UUID userId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();

        ProductEvent productEvent = ProductEvent.create(
                "benchmark:source_submit",
                userId,
                projectId,
                "server",
                "BENCHMARK_ANALYSIS",
                "PRODUCT_PROMOTION",
                Map.of("source_domain", "youtube.com", "platform", "YOUTUBE"),
                "trace-product"
        );
        productEventRepository.saveAndFlush(productEvent);

        AuditEvent auditEvent = AuditEvent.create(
                "admin:monitoring_view",
                userId,
                "ADMIN",
                null,
                projectId,
                "trace-audit",
                "SUCCESS",
                null,
                Map.of("section", "overview")
        );
        auditEventRepository.saveAndFlush(auditEvent);

        String idempotencyKey = "ai-event:" + UUID.randomUUID();
        AiObservabilityEvent aiEvent = AiObservabilityEvent.create(
                idempotencyKey,
                "llm:call_complete",
                projectId,
                userId,
                "workflow",
                "run",
                "handle_generation_request",
                1,
                "generation",
                "generation_filming_guide_prompt",
                "v1",
                "gemini-3.1-flash-lite",
                "quality",
                100,
                50,
                10,
                7,
                167,
                90,
                50,
                BigDecimal.valueOf(0.001),
                1234L,
                "STOP",
                "passed",
                null,
                null,
                null,
                null,
                null,
                Map.of("root_keys", "scenes")
        );
        aiObservabilityEventRepository.saveAndFlush(aiEvent);
        entityManager.clear();

        ProductEvent savedProductEvent = productEventRepository.findById(productEvent.getProductEventId()).orElseThrow();
        AuditEvent savedAuditEvent = auditEventRepository.findById(auditEvent.getAuditEventId()).orElseThrow();
        AiObservabilityEvent savedAiEvent = aiObservabilityEventRepository.findByIdempotencyKey(idempotencyKey).orElseThrow();

        assertThat(savedProductEvent.getProperties()).containsEntry("source_domain", "youtube.com");
        assertThat(savedAuditEvent.getProperties()).containsEntry("section", "overview");
        assertThat(savedAiEvent.getPayloadSummary()).containsEntry("root_keys", "scenes");
        assertThat(aiObservabilityEventRepository.existsByIdempotencyKey(idempotencyKey)).isTrue();
        assertThat(productEventRepository.countByEventNameSince(LocalDateTime.now().minusMinutes(10)))
                .singleElement()
                .satisfies(row -> {
                    assertThat(row.getLabel()).isEqualTo("benchmark:source_submit");
                    assertThat(row.getCount()).isEqualTo(1L);
                });
        assertThat(aiObservabilityEventRepository.sumTokensByPromptSince(LocalDateTime.now().minusMinutes(10)))
                .singleElement()
                .satisfies(row -> {
                    assertThat(row.getPromptName()).isEqualTo("generation_filming_guide_prompt");
                    assertThat(row.getModelName()).isEqualTo("gemini-3.1-flash-lite");
                    assertThat(row.getInputTokens()).isEqualTo(100L);
                    assertThat(row.getOutputTokens()).isEqualTo(50L);
                    assertThat(row.getCachedTokens()).isEqualTo(10L);
                    assertThat(row.getThoughtsTokens()).isEqualTo(7L);
                    assertThat(row.getTotalTokens()).isEqualTo(167L);
                    assertThat(row.getBillableInputTokens()).isEqualTo(90L);
                    assertThat(row.getBillableOutputTokens()).isEqualTo(50L);
                });
        assertThat(aiObservabilityEventRepository.percentileLatencyByPromptSince(LocalDateTime.now().minusMinutes(10)))
                .singleElement()
                .satisfies(row -> {
                    assertThat(row.getPromptName()).isEqualTo("generation_filming_guide_prompt");
                    assertThat(row.getP50LatencyMs()).isEqualTo(1234.0d);
                    assertThat(row.getP95LatencyMs()).isEqualTo(1234.0d);
                });

        AiObservabilityEvent duplicate = AiObservabilityEvent.create(
                idempotencyKey,
                "llm:call_complete",
                projectId,
                userId,
                "workflow",
                "run",
                "handle_generation_request",
                1,
                "generation",
                "generation_filming_guide_prompt",
                "v1",
                "gemini-3.1-flash-lite",
                "quality",
                100,
                50,
                10,
                7,
                167,
                90,
                50,
                BigDecimal.valueOf(0.001),
                1234L,
                "STOP",
                "passed",
                null,
                null,
                null,
                null,
                null,
                Map.of("root_keys", "scenes")
        );

        assertThatThrownBy(() -> aiObservabilityEventRepository.saveAndFlush(duplicate))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void observabilityRetentionDeletes_shouldDeleteRowsOlderThanCutoff() {
        UUID userId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        ProductEvent productEvent = ProductEvent.create(
                "project:create",
                userId,
                projectId,
                "server",
                "PROJECT_CREATED",
                null,
                Map.of("project_id", projectId.toString()),
                "trace-product-retention"
        );
        productEventRepository.saveAndFlush(productEvent);

        AuditEvent auditEvent = AuditEvent.create(
                "admin:monitoring_view",
                userId,
                "ADMIN",
                null,
                projectId,
                "trace-audit-retention",
                "SUCCESS",
                null,
                Map.of("section", "logs")
        );
        auditEventRepository.saveAndFlush(auditEvent);

        AiObservabilityEvent aiEvent = AiObservabilityEvent.create(
                "ai-event-retention:" + UUID.randomUUID(),
                "llm:call_complete",
                projectId,
                userId,
                "workflow",
                "run",
                "handle_generation_request",
                1,
                "generation",
                "generation_filming_guide_prompt",
                "v1",
                "gemini-3.1-flash-lite",
                "quality",
                100,
                50,
                10,
                7,
                167,
                90,
                50,
                BigDecimal.valueOf(0.001),
                1234L,
                "STOP",
                "passed",
                null,
                null,
                null,
                null,
                null,
                Map.of("root_keys", "scenes")
        );
        aiObservabilityEventRepository.saveAndFlush(aiEvent);

        entityManager.createNativeQuery("update product_events set occurred_at = ? where product_event_id = ?")
                .setParameter(1, LocalDateTime.now().minusDays(181))
                .setParameter(2, productEvent.getProductEventId())
                .executeUpdate();
        entityManager.createNativeQuery("update ai_observability_events set occurred_at = ? where ai_event_id = ?")
                .setParameter(1, LocalDateTime.now().minusDays(61))
                .setParameter(2, aiEvent.getAiEventId())
                .executeUpdate();
        entityManager.createNativeQuery("update audit_events set occurred_at = ? where audit_event_id = ?")
                .setParameter(1, LocalDateTime.now().minusDays(366))
                .setParameter(2, auditEvent.getAuditEventId())
                .executeUpdate();

        assertThat(productEventRepository.deleteAllOccurredBefore(LocalDateTime.now().minusDays(180))).isEqualTo(1);
        assertThat(aiObservabilityEventRepository.deleteAllOccurredBefore(LocalDateTime.now().minusDays(60))).isEqualTo(1);
        assertThat(auditEventRepository.deleteAllOccurredBefore(LocalDateTime.now().minusDays(365))).isEqualTo(1);
    }

    private static LocalDateTime postgresTimestamp(LocalDateTime value) {
        return value.truncatedTo(ChronoUnit.MICROS);
    }
}
