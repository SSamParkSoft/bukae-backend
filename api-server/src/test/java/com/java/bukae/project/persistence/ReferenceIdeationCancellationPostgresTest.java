package com.java.bukae.project.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.config.JpaConfig;
import com.java.bukae.project.entity.CommonReferenceAnalysis;
import com.java.bukae.project.entity.CommonReferenceAnalysisDispatch;
import com.java.bukae.project.entity.CommonReferenceAnalysisStatus;
import com.java.bukae.project.entity.ReferenceFailure;
import com.java.bukae.project.ideation.ReferenceIdeationContractValidator;
import com.java.bukae.project.ideation.ReferenceIdeationService;
import com.java.bukae.project.repository.CommonReferenceAnalysisDispatchRepository;
import com.java.bukae.project.repository.CommonReferenceAnalysisRepository;
import com.java.bukae.project.service.CommonReferenceAnalysisDispatchService;
import com.java.bukae.project.service.CommonReferenceAnalysisService;
import com.java.bukae.project.service.CommonReferenceThumbnailAssembler;
import com.java.bukae.project.service.ReferenceHistoryLeafNormalizer;
import com.java.bukae.project.service.ReferenceThumbnailStorageService;
import com.java.bukae.project.workflow.common.CommonReferenceAnalysisTemporalActivitiesImpl;
import com.java.bukae.project.workflow.common.CommonReferenceAnalysisTemporalContract;
import com.java.bukae.project.workflow.common.CommonReferenceAnalysisWorkflow;
import com.java.bukae.project.workflow.common.CommonReferenceAnalysisWorkflowImpl;
import com.java.bukae.project.workflow.common.ReferenceIdeationAiActivities;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.config.CreditProperties;
import com.java.bukae.user.entity.credit.CreditEventType;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.credit.CreditEventRepository;
import com.java.bukae.user.service.credit.CreditCostPolicy;
import com.java.bukae.user.service.credit.CreditService;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.credit.BetaCreditGrantService;
import com.java.bukae.user.service.credit.CreditGrantService;
import com.java.bukae.user.service.credit.CreditLedgerService;
import com.java.bukae.user.service.credit.CreditReservationService;
import com.java.bukae.user.service.billing.CreditPolicyCatalogV1;
import com.java.bukae.user.service.credit.CreditAccountQueryService;
import io.temporal.api.common.v1.WorkflowExecution;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowFailedException;
import io.temporal.client.WorkflowOptions;
import io.temporal.client.WorkflowStub;
import io.temporal.testing.TestWorkflowEnvironment;
import io.temporal.failure.CanceledFailure;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.time.LocalDateTime;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("postgres")
@DataJpaTest(showSql = false)
@Testcontainers
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnableConfigurationProperties(CreditProperties.class)
@Import({JpaConfig.class, ReferenceIdeationService.class, ReferenceIdeationContractValidator.class,
        CommonReferenceAnalysisService.class, CommonReferenceAnalysisTemporalActivitiesImpl.class,
        CreditPolicyCatalogV1.class, CreditCostPolicy.class, CreditService.class, CreditLedgerService.class,
        CreditReservationService.class, CreditGrantService.class, BetaCreditGrantService.class,
        AccountLifecycleFence.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Timeout(30)
class ReferenceIdeationCancellationPostgresTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", POSTGRES::getDriverClassName);
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create");
        registry.add("spring.flyway.enabled", () -> "false");
    }

    @Autowired private UserRepository users;
    @Autowired private CommonReferenceAnalysisRepository analyses;
    @Autowired private CommonReferenceAnalysisDispatchRepository dispatches;
    @Autowired private ReferenceIdeationService ideationService;
    @Autowired private CommonReferenceAnalysisTemporalActivitiesImpl persistenceActivities;
    @Autowired private PlatformTransactionManager transactionManager;
    @MockitoBean private CommonReferenceAnalysisDispatchService dispatchService;
    @MockitoBean private ReferenceThumbnailStorageService thumbnailStorage;
    @MockitoBean private ReferenceHistoryLeafNormalizer leafNormalizer;
    @MockitoBean private CommonReferenceThumbnailAssembler thumbnails;
    @Autowired private CreditService creditService;
    @Autowired private CreditLedgerService creditLedgerService;
    @Autowired private CreditEventRepository creditEventRepository;
    @MockitoBean private CreditAccountQueryService creditAccountQueryService;

    @Test
    void paidCandidateKeysetQueryAcceptsNullableCursorOnPostgres() {
        CommonReferenceAnalysis analysis = new TransactionTemplate(transactionManager).execute(status -> {
            UUID userId = users.saveAndFlush(User.builder().email(UUID.randomUUID() + "@example.com")
                    .name("reconcile-query-test").provider("test").providerId(UUID.randomUUID().toString()).build()).getId();
            return analyses.saveAndFlush(CommonReferenceAnalysis.createReferenceIdeation(
                    userId, List.of(UUID.randomUUID(), UUID.randomUUID()), "reconcile-query-key"));
        });
        creditLedgerService.reserve(analysis.getUserId(), 200L, "reservation:" + analysis.getCommonAnalysisId(),
                analysis.getCommonAnalysisId(), "reference ideation creation");

        List<CommonReferenceAnalysis> candidates = analyses.findTopPaidIdeationCandidates(
                CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1,
                List.of(CommonReferenceAnalysisStatus.QUEUED), LocalDateTime.now().plusSeconds(1), null, null,
                PageRequest.of(0, 20));

        assertThat(candidates).extracting(CommonReferenceAnalysis::getCommonAnalysisId)
                .contains(analysis.getCommonAnalysisId());
    }

    @Test
    @SuppressWarnings("unchecked")
    void cancellingRunningAiPersistsExpiredAndRejectsLateSuccess() throws Exception {
        Map<String, Object> input;
        Map<String, Object> validResult;
        try (var request = getClass().getResourceAsStream("/contracts/reference-ideation-internal-v1/fixtures/request-valid.json");
             var result = getClass().getResourceAsStream("/contracts/reference-ideation-internal-v1/fixtures/result-bound-valid.json")) {
            input = new ObjectMapper().readValue(request, Map.class);
            validResult = new ObjectMapper().readValue(result, Map.class);
        }
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        CommonReferenceAnalysis analysis = transaction.execute(status -> {
            UUID userId = users.saveAndFlush(User.builder().email(UUID.randomUUID() + "@example.com")
                    .name("cancellation-test").provider("test").providerId(UUID.randomUUID().toString()).build()).getId();
            List<UUID> sourceIds = ((List<String>) input.get("sourceIds")).stream().map(UUID::fromString).toList();
            return analyses.saveAndFlush(CommonReferenceAnalysis.createReferenceIdeation(userId, sourceIds, "cancel-key"));
        });
        UUID id = analysis.getCommonAnalysisId();
        String workflowId = "ideation-cancel-" + id;
        String requestHash = "cancel-request-hash";
        Map<String, Object> request = new LinkedHashMap<>(input);
        request.put("schemaVersion", CommonReferenceAnalysisTemporalContract.WORKFLOW_INPUT_VERSION);
        request.put("commonAnalysisId", id.toString());
        request.put("referenceIdeationId", id.toString());
        request.put("userId", analysis.getUserId().toString());
        request.put("workflowId", workflowId);
        request.put("idempotencyKey", "cancel-key");
        request.put("requestHash", requestHash);
        transaction.executeWithoutResult(status -> dispatches.saveAndFlush(CommonReferenceAnalysisDispatch.pending(
                id, analysis.getUserId(), "cancel-key", requestHash, workflowId, request)));
        creditLedgerService.reserve(analysis.getUserId(), 200L, "reservation:" + id, id,
                "reference ideation creation");

        BlockingAi ai = new BlockingAi();
        try (TestWorkflowEnvironment temporal = TestWorkflowEnvironment.newInstance()) {
            temporal.newWorker(CommonReferenceAnalysisTemporalContract.LIFECYCLE_TASK_QUEUE)
                    .registerWorkflowImplementationTypes(CommonReferenceAnalysisWorkflowImpl.class);
            temporal.newWorker(CommonReferenceAnalysisTemporalContract.PERSISTENCE_TASK_QUEUE)
                    .registerActivitiesImplementations(persistenceActivities);
            temporal.newWorker(CommonReferenceAnalysisTemporalContract.AI_TASK_QUEUE).registerActivitiesImplementations(ai);
            temporal.start();
            CommonReferenceAnalysisWorkflow workflow = temporal.getWorkflowClient().newWorkflowStub(
                    CommonReferenceAnalysisWorkflow.class, WorkflowOptions.newBuilder().setWorkflowId(workflowId)
                            .setTaskQueue(CommonReferenceAnalysisTemporalContract.LIFECYCLE_TASK_QUEUE).build());
            WorkflowExecution execution = WorkflowClient.start(workflow::run, request);
            try {
                assertThat(ai.started.await(10, TimeUnit.SECONDS)).as("AI activity actually started").isTrue();
                assertThat(creditService.getBalance(analysis.getUserId())).isEqualTo(2_800L);
                assertThat(analyses.findById(id).orElseThrow().getStatus()).isEqualTo(CommonReferenceAnalysisStatus.ANALYZING);
                WorkflowStub stub = WorkflowStub.fromTyped(workflow);
                stub.cancel();
                assertThatThrownBy(() -> stub.getResult(10, TimeUnit.SECONDS, Map.class))
                        .isInstanceOf(WorkflowFailedException.class).hasCauseInstanceOf(CanceledFailure.class);

                CommonReferenceAnalysis expired = analyses.findById(id).orElseThrow();
                assertThat(expired.getStatus()).isEqualTo(CommonReferenceAnalysisStatus.EXPIRED);
                assertThat(expired.getFailure()).isEqualTo(ReferenceFailure.EXPIRED);
                assertThat(expired.getResultPayload()).isNull();
                assertThat(dispatches.findByCommonAnalysisId(id).orElseThrow().getLastRunId()).isEqualTo(execution.getRunId());
                assertThat(ideationService.persistIdeationResult(analysis.getUserId(), id, validResult,
                        workflowId, execution.getRunId(), requestHash).status()).isEqualTo(CommonReferenceAnalysisStatus.EXPIRED);
                assertThat(analyses.findById(id).orElseThrow().getResultPayload()).isNull();
                assertThat(ai.calls.get()).isEqualTo(1);
                assertThat(creditService.getBalance(analysis.getUserId())).isEqualTo(3_000L);
                assertThat(creditEventRepository.findByReferenceIdAndEventType(id, CreditEventType.RESERVATION)
                        .orElseThrow().getReleasedAmount()).isEqualTo(200L);
            } finally {
                ai.release.countDown();
            }
        }
    }

    public static class BlockingAi implements ReferenceIdeationAiActivities {
        private final CountDownLatch started = new CountDownLatch(1);
        private final CountDownLatch release = new CountDownLatch(1);
        private final AtomicInteger calls = new AtomicInteger();

        @Override
        public Map<String, Object> analyzeReferenceIdeation(Map<String, Object> request) {
            calls.incrementAndGet();
            started.countDown();
            try {
                if (!release.await(15, TimeUnit.SECONDS)) throw new IllegalStateException("test AI was not released");
                return Map.of();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(interrupted);
            }
        }
    }
}
