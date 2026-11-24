package com.java.bukae.project.persistence;

import com.java.bukae.config.JpaConfig;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.admission.PublicAdmissionCoordinator;
import com.java.bukae.project.dto.request.CreateReferenceAnalysisRequest;
import com.java.bukae.project.dto.response.ReferenceAnalysisResponse;
import com.java.bukae.project.repository.*;
import com.java.bukae.project.service.ReferenceIntelligenceService;
import com.java.bukae.project.service.ReferenceAnalysisDispatchService;
import com.java.bukae.project.workflow.ReferenceAnalysisDispatchReadiness;
import com.java.bukae.project.workflow.reference.ReferenceAnalysisTemporalGateway;
import com.java.bukae.user.entity.account.Role;
import com.java.bukae.user.entity.plan.PlanOperationStatus;
import com.java.bukae.user.repository.plan.*;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.plan.PlanAccessService;
import com.java.bukae.user.service.subscription.CurrentSubscriptionStateService;
import java.time.Clock;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import com.java.bukae.project.entity.*;
import com.java.bukae.project.repository.ReferenceAnalysisRepository;
import com.java.bukae.project.repository.ReferenceCategoryRepository;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.repository.account.UserRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.time.LocalDateTime;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;

@Tag("postgres")
@DataJpaTest
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaConfig.class, AccountLifecycleFence.class})
class ReferenceSourceMetadataPostgresTest {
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

    @Autowired ReferenceAnalysisRepository references;
    @Autowired ReferenceCategoryRepository categories;
    @Autowired UserRepository users;
    @Autowired JdbcTemplate jdbc;
    @Autowired EntityManager entityManager;
    @Autowired PlatformTransactionManager transactionManager;

    @Autowired CommonReferenceAnalysisRepository commonReferences;
    @Autowired ReferencePromptRepository prompts;
    @Autowired ReferenceCleanupReceiptRepository cleanupReceipts;
    @Autowired ReferenceAnalysisDispatchRepository dispatches;
    @Autowired PlanOperationRepository operations;
    @Autowired PlanResourceGrantRepository grants;
    @Autowired PlanSubscriptionLockRepository planSubscriptions;
    @Autowired ProGiftGrantRepository giftGrants;
    @Autowired AccountLifecycleFence fence;

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void durableAdmissionSurvivesIndependentCoordinatorsAndServiceReconstruction() throws Exception {
        UUID owner = adminUser();
        var request = new CreateReferenceAnalysisRequest("https://youtu.be/admission", " original ", List.of(), " ");
        var start = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> {
                start.await();
                return admit(owner, "durable", request);
            });
            var second = executor.submit(() -> {
                start.await();
                return admit(owner, "durable", request);
            });
            UUID id = first.get(15, TimeUnit.SECONDS).referenceAnalysisId();
            assertThat(second.get(15, TimeUnit.SECONDS).referenceAnalysisId()).isEqualTo(id);
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                ReferenceAnalysis stored = references.findById(id).orElseThrow();
                stored.updateTitle("edited");
                stored.updateMemo("edited");
            });
            // Both coordinator and service are freshly constructed; no process-local cache can serve replay.
            assertThat(admit(owner, "durable", new CreateReferenceAnalysisRequest(
                    " https://youtu.be/admission ", "original", null, null)).referenceAnalysisId()).isEqualTo(id);
            assertAdmissionCounts(owner, 1);
            assertThatThrownBy(() -> admit(owner, "durable", new CreateReferenceAnalysisRequest(
                    "https://youtu.be/different", "original", null, null)))
                    .isInstanceOf(BusinessException.class)
                    .extracting(error -> ((BusinessException) error).getErrorCode())
                    .isEqualTo(ErrorCode.REFERENCE_ANALYSIS_IDEMPOTENCY_KEY_REUSED);
            assertAdmissionCounts(owner, 1);
            UUID other = adminUser();
            assertThat(admit(other, "durable", request).referenceAnalysisId()).isNotEqualTo(id);
            assertAdmissionCounts(other, 1);
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void admissionRollsBackFingerprintPlanAndDispatchTogetherAndFailedReplayStaysConflict() {
        UUID owner = adminUser();
        var request = new CreateReferenceAnalysisRequest("https://youtu.be/rollback", null, null, null);
        var service = admissionService();
        var coordinator = new PublicAdmissionCoordinator(new ObjectMapper(), transactionManager, fence);
        assertThatThrownBy(() -> coordinator.admit(owner, "reference", "rollback", request, () -> {
            service.createIndividual(owner, request, "rollback");
            throw new IllegalStateException("fail before commit");
        })).isInstanceOf(IllegalStateException.class);
        assertAdmissionCounts(owner, 0);
        UUID id = admit(owner, "rollback", request).referenceAnalysisId();
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            admissionPlan().fail(owner, id);
            references.findById(id).orElseThrow().fail(ReferenceFailure.INTERNAL);
        });
        assertThatThrownBy(() -> admit(owner, "rollback", request))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode())
                .isEqualTo(ErrorCode.PLAN_OPERATION_CONFLICT);
        assertThat(operations.findByOperationId(id).orElseThrow().getStatus()).isEqualTo(PlanOperationStatus.FAILED);
        assertAdmissionCounts(owner, 1);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void tenNewAdmissionsRemainQueuedWithoutPendingCountCapAndPlanDenialWritesNothing() {
        UUID owner = adminUser();
        for (int index = 0; index < 10; index++) {
            var result = admit(owner, "queued-" + index, new CreateReferenceAnalysisRequest(
                    "https://youtu.be/queued-" + index, null, null, null));
            assertThat(result.status()).isEqualTo(ReferenceAnalysisStatus.QUEUED);
        }
        assertAdmissionCounts(owner, 10);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM plan_operations WHERE user_id=? AND status='IN_FLIGHT'",
                Integer.class, owner)).isEqualTo(10);
        UUID denied = new TransactionTemplate(transactionManager).execute(status -> {
            UUID id = user();
            users.findById(id).orElseThrow().markBetaTrialIneligible();
            return id;
        });
        assertThatThrownBy(() -> admit(denied, "denied", new CreateReferenceAnalysisRequest(
                "https://youtu.be/denied", null, null, null))).isInstanceOf(BusinessException.class);
        assertAdmissionCounts(denied, 0);
    }

    private UUID adminUser() {
        return new TransactionTemplate(transactionManager).execute(status -> users.saveAndFlush(User.builder()
                .email(UUID.randomUUID() + "@example.com").name("admission-admin").provider("test")
                .providerId(UUID.randomUUID().toString()).roles(Set.of(Role.ADMIN)).build()).getId());
    }

    private ReferenceAnalysisResponse admit(UUID owner, String key, CreateReferenceAnalysisRequest request) {
        ReferenceIntelligenceService service = admissionService();
        return new PublicAdmissionCoordinator(new ObjectMapper(), transactionManager, fence)
                .admit(owner, "reference", key, request, () -> service.createIndividual(owner, request, key));
    }

    private PlanAccessService admissionPlan() {
        var subscriptionState = mock(CurrentSubscriptionStateService.class);
        org.mockito.BDDMockito.given(subscriptionState.state(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any())).willReturn(
                com.java.bukae.user.service.subscription.CurrentSubscriptionState.BETA);
        return new PlanAccessService(operations, grants, planSubscriptions, giftGrants, users, fence,
                subscriptionState, Clock.systemUTC());
    }

    private ReferenceIntelligenceService admissionService() {
        PlanAccessService plan = admissionPlan();
        var dispatch = new ReferenceAnalysisDispatchService(dispatches, references,
                mock(ReferenceAnalysisTemporalGateway.class), new ObjectMapper(), transactionManager, fence,
                plan, mock(ReferenceAnalysisDispatchReadiness.class), command -> { });
        return new ReferenceIntelligenceService(references, commonReferences, prompts, categories, cleanupReceipts,
                fence, plan, new PersistenceTimeBudget(entityManager), dispatch);
    }

    private void assertAdmissionCounts(UUID owner, int expected) {
        for (String table : List.of("reference_analyses", "reference_analysis_dispatches", "plan_operations")) {
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE user_id=?", Integer.class, owner))
                    .as(table).isEqualTo(expected);
        }
    }

    @Test
    void metricSortsApplyBeforePagingWithZeroMissingFiltersAndStableTies() {
        UUID owner = user();
        UUID other = user();
        var category = categories.saveAndFlush(ReferenceCategory.create(owner, "included", "included"));
        var excludedCategory = categories.saveAndFlush(ReferenceCategory.create(owner, "excluded", "excluded"));
        var expected = new ArrayList<ReferenceAnalysis>();
        for (int i = 0; i < 25; i++) expected.add(row(owner, "YOUTUBE", ReferenceAnalysisStatus.QUEUED, i, category));
        row(owner, "YOUTUBE", ReferenceAnalysisStatus.QUEUED, null, category);
        row(other, "YOUTUBE", ReferenceAnalysisStatus.QUEUED, 9999, category);
        row(owner, "INSTAGRAM", ReferenceAnalysisStatus.QUEUED, 9999, category);
        row(owner, "YOUTUBE", ReferenceAnalysisStatus.FAILED, 9999, category);
        row(owner, "YOUTUBE", ReferenceAnalysisStatus.QUEUED, 9999, excludedCategory);
        var legacy = row(owner, "YOUTUBE", ReferenceAnalysisStatus.QUEUED, 9999, category);
        jdbc.update("UPDATE reference_analyses SET contract_version = NULL WHERE reference_analysis_id = ?", legacy.getReferenceAnalysisId());
        row(owner, "YOUTUBE", ReferenceAnalysisStatus.COMPLETED, 9999, category);
        LocalDateTime tied = LocalDateTime.of(2026, 10, 27, 0, 0);
        for (var item : expected) jdbc.update("UPDATE reference_analyses SET created_at = ? WHERE reference_analysis_id = ?", tied, item.getReferenceAnalysisId());
        var tieA = row(owner, "YOUTUBE", ReferenceAnalysisStatus.QUEUED, 24, category);
        var tieB = row(owner, "YOUTUBE", ReferenceAnalysisStatus.QUEUED, 24, category);
        for (var item : List.of(tieA, tieB)) jdbc.update("UPDATE reference_analyses SET created_at = ? WHERE reference_analysis_id = ?", tied.plusDays(1), item.getReferenceAnalysisId());
        entityManager.clear();
        var ids = new ArrayList<UUID>();
        List<UUID> tiedIds = List.of(tieA.getReferenceAnalysisId(), tieB.getReferenceAnalysisId()).stream().sorted(Comparator.comparing(UUID::toString)).toList();
        for (String metric : List.of("viewCount", "likeCount", "commentCount", "shareCount", "saveCount")) {
            var first = references.findHistoryMetricDesc(owner, "QUEUED", category.getCategoryId(), "YOUTUBE", metric, PageRequest.of(0, 20));
            var second = references.findHistoryMetricDesc(owner, "QUEUED", category.getCategoryId(), "YOUTUBE", metric, PageRequest.of(1, 20));
            assertThat(first.getTotalElements()).isEqualTo(27);
            assertThat(second.getTotalElements()).isEqualTo(27);
            assertThat(first.getContent()).hasSize(20);
            assertThat(second.getContent()).hasSize(7);
            assertThat(first.getContent().subList(0, 2)).extracting(ReferenceAnalysis::getReferenceAnalysisId).containsExactlyElementsOf(tiedIds);
            assertThat(second.getContent().getLast().getSourceMetadata()).containsEntry(metric, 0);
            ids.clear();
            first.forEach(item -> ids.add(item.getReferenceAnalysisId()));
            second.forEach(item -> ids.add(item.getReferenceAnalysisId()));
            assertThat(ids).doesNotHaveDuplicates().hasSize(27);
        }
        var allStatuses = references.findHistoryMetricDesc(owner, null, category.getCategoryId(), "YOUTUBE", "viewCount", PageRequest.of(0, 20));
        assertThat(allStatuses.getTotalElements()).isEqualTo(28); // Failed included; incompatible completed row excluded.
        var dateSorted = references.findHistoryCreatedAtDesc(owner, "QUEUED", category.getCategoryId(), "YOUTUBE", PageRequest.of(0, 20));
        assertThat(dateSorted.getTotalElements()).isEqualTo(28); // Null metadata retained in existing date sorts.
    }

    @Test
    void malformedOptionalTextCannotAbortCoreAuthorizationJsonbWrite() {
        UUID owner = user();
        var initial = row(owner, "YOUTUBE", ReferenceAnalysisStatus.QUEUED, null);
        var service = new com.java.bukae.project.service.ReferenceIntelligenceService(references,
                org.mockito.Mockito.mock(com.java.bukae.project.repository.CommonReferenceAnalysisRepository.class),
                org.mockito.Mockito.mock(com.java.bukae.project.repository.ReferencePromptRepository.class), categories,
                org.mockito.Mockito.mock(com.java.bukae.project.repository.ReferenceCleanupReceiptRepository.class),
                org.mockito.Mockito.mock(com.java.bukae.user.service.account.AccountLifecycleFence.class),
                org.mockito.Mockito.mock(com.java.bukae.user.service.plan.PlanAccessService.class),
                org.mockito.Mockito.mock(PersistenceTimeBudget.class),
                org.mockito.Mockito.mock(com.java.bukae.project.service.ReferenceAnalysisDispatchService.class));
        var snapshot = new LinkedHashMap<>(snapshot(0));
        snapshot.put("title", "invalid" + (char) 0);
        snapshot.put("caption", "invalid" + (char) 0xD800);
        snapshot.put("comments", Map.of("selection", "LATEST", "items", List.of(Map.of("text", "invalid" + (char) 0))));
        service.authorizeAfterMetadata(owner, initial.getReferenceAnalysisId(), new java.math.BigDecimal("120"), List.of(), null, snapshot);
        references.flush();
        entityManager.clear();
        var persisted = references.findById(initial.getReferenceAnalysisId()).orElseThrow();
        assertThat(persisted.getStatus()).isEqualTo(ReferenceAnalysisStatus.ANALYZING);
        assertThat(persisted.getSourceMetadata()).containsEntry("viewCount", 0).doesNotContainKeys("title", "caption");
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void nullableMigrationPreservesHistoricalRowAndSupportsJsonbRoundTrip() throws Exception {
        var transaction = new TransactionTemplate(transactionManager);
        UUID owner = transaction.execute(status -> user());
        UUID id = transaction.execute(status -> row(owner, "YOUTUBE", ReferenceAnalysisStatus.QUEUED, null).getReferenceAnalysisId());
        try (var connection = DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
             var statement = connection.createStatement()) {
            statement.execute("ALTER TABLE public.reference_analyses DROP COLUMN source_metadata");
            String migration = Files.readString(Path.of("../ops/database/2026-10-27-reference-source-metadata.sql"));
            statement.execute(migration);
            statement.execute(migration);
        }
        assertThat(jdbc.queryForObject("SELECT data_type FROM information_schema.columns WHERE table_name = 'reference_analyses' AND column_name = 'source_metadata'", String.class)).isEqualTo("jsonb");
        transaction.executeWithoutResult(status -> {
            var historical = references.findById(id).orElseThrow();
            assertThat(historical.getSourceMetadata()).isNull();
            historical.attachSourceMetadata(snapshot(0));
            references.saveAndFlush(historical);
        });
        transaction.executeWithoutResult(status -> assertThat(references.findById(id).orElseThrow().getSourceMetadata()).containsEntry("viewCount", 0));
    }

    private UUID user() {
        return users.saveAndFlush(User.builder().email(UUID.randomUUID() + "@example.com").name("source-metadata")
                .provider("test").providerId(UUID.randomUUID().toString()).build()).getId();
    }

    private ReferenceAnalysis row(UUID owner, String platform, ReferenceAnalysisStatus status, Integer count, ReferenceCategory... category) {
        var analysis = ReferenceAnalysis.create(owner, UUID.randomUUID(), "https://youtu.be/snapshot", platform,
                UUID.randomUUID().toString(), "title", null, UUID.randomUUID().toString(), Set.of(category));
        if (count != null) analysis.attachSourceMetadata(snapshot(count));
        if (status == ReferenceAnalysisStatus.FAILED) analysis.fail(ReferenceFailure.INTERNAL);
        if (status == ReferenceAnalysisStatus.COMPLETED) analysis.complete(Map.of("schemaVersion", "legacy.v1"));
        return references.saveAndFlush(analysis);
    }

    private Map<String, Object> snapshot(int count) {
        return Map.of("schemaVersion", "reference-source-metadata.v1", "collectedAt", "2026-10-27T01:00:00Z",
                "viewCount", count, "likeCount", count, "commentCount", count, "shareCount", count, "saveCount", count);
    }
}
