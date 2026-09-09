package com.java.bukae.project.persistence;

import com.java.bukae.config.JpaConfig;
import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.ideation.CreateReferenceIdeationRequest;
import com.java.bukae.project.ideation.ReferenceIdeationResponse;
import com.java.bukae.project.ideation.ReferenceIdeationContractValidator;
import com.java.bukae.project.ideation.ReferenceIdeationService;
import com.java.bukae.project.repository.CommonReferenceAnalysisDispatchRepository;
import com.java.bukae.project.repository.CommonReferenceAnalysisLineageRepository;
import com.java.bukae.project.repository.CommonReferenceAnalysisRepository;
import com.java.bukae.project.repository.ReferenceAnalysisRepository;
import com.java.bukae.project.service.CommonReferenceAnalysisDispatchService;
import com.java.bukae.project.service.ReferenceThumbnailStorageService;
import com.java.bukae.project.workflow.ProjectWorkflowStartResult;
import com.java.bukae.project.workflow.common.CommonReferenceAnalysisTemporalGateway;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.config.CreditProperties;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.credit.CreditEventRepository;
import com.java.bukae.user.entity.credit.CreditEventType;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.billing.CreditPolicyCatalogV1;
import com.java.bukae.user.service.credit.CreditCostPolicy;
import com.java.bukae.user.service.credit.BetaCreditGrantService;
import com.java.bukae.user.service.credit.CreditGrantService;
import com.java.bukae.user.service.credit.CreditLedgerService;
import com.java.bukae.user.service.credit.CreditReservationService;
import com.java.bukae.user.service.credit.CreditService;
import com.java.bukae.user.service.credit.CreditAccountQueryService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.java.bukae.project.entity.CommonReferenceAnalysisStatus;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.HistoryMutationOperationRepository;
import com.java.bukae.project.service.HistoryMutationService;
import com.java.bukae.project.dto.request.HistoryMutationRequest;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.doReturn;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Production-path admission race: the real Spring proxy and PostgreSQL row
 * lock must make the loser replay the winner rather than raise a unique-key
 * error or create duplicate lineage/dispatch rows.
 */
@Tag("postgres")
@DataJpaTest(showSql = false)
@ActiveProfiles("test")
@EnableConfigurationProperties(CreditProperties.class)
@Import({JpaConfig.class, ReferenceIdeationService.class, ReferenceIdeationContractValidator.class,
        CommonReferenceAnalysisDispatchService.class, CreditPolicyCatalogV1.class, CreditCostPolicy.class,
        CreditService.class, CreditLedgerService.class, CreditReservationService.class, CreditGrantService.class,
        BetaCreditGrantService.class, AccountLifecycleFence.class})
@Testcontainers
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Timeout(value = 30, unit = TimeUnit.SECONDS)
class ReferenceIdeationAdmissionConcurrencyPostgresTest {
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
        registry.add("spring.task.scheduling.enabled", () -> "false");
        registry.add("app.temporal.enabled", () -> "true");
        registry.add("app.temporal.reference-ideation-enabled", () -> "true");
    }

    @Autowired private UserRepository userRepository;
    @Autowired private ReferenceAnalysisRepository referenceRepository;
    @Autowired private ReferenceIdeationService ideationService;
    @Autowired private CommonReferenceAnalysisRepository commonRepository;
    @Autowired private CommonReferenceAnalysisDispatchRepository dispatchRepository;
    @Autowired private CommonReferenceAnalysisLineageRepository lineageRepository;

    @MockitoBean
    private CommonReferenceAnalysisTemporalGateway temporalGateway;

    @MockitoBean
    private ReferenceThumbnailStorageService thumbnailStorageService;

    @Autowired private CreditService creditService;
    @Autowired private CreditLedgerService creditLedgerService;
    @Autowired private CreditEventRepository creditEventRepository;
    @MockitoBean private CreditAccountQueryService creditAccountQueryService;
    @MockitoSpyBean private CreditCostPolicy creditCostPolicy;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private ProjectRepository projectRepository;
    @Autowired private HistoryMutationOperationRepository historyOperationRepository;

    @Test
    void same128CharacterKeyAndBodyProduceOneQueuedIdeation() throws Exception {
        User user = userRepository.saveAndFlush(User.builder()
                .email("ideation-race-" + UUID.randomUUID() + "@example.com")
                .name("ideation-race")
                .provider("test")
                .providerId("ideation-race-" + UUID.randomUUID())
                .build());
        ReferenceAnalysis first = completedReference(user.getId(), "race-a");
        ReferenceAnalysis second = completedReference(user.getId(), "race-b");
        CreateReferenceIdeationRequest request = new CreateReferenceIdeationRequest(List.of(
                new CreateReferenceIdeationRequest.SourceSelection(first.getSourceId().toString(), first.getReferenceAnalysisId().toString()),
                new CreateReferenceIdeationRequest.SourceSelection(second.getSourceId().toString(), second.getReferenceAnalysisId().toString())));
        String key = "k".repeat(128);
        given(temporalGateway.startWorkflow(any(), anyString()))
                .willAnswer(invocation -> ProjectWorkflowStartResult.started(
                        invocation.getArgument(1, String.class), "race-run"));

        CyclicBarrier ready = new CyclicBarrier(2);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<ReferenceIdeationResponse> left = executor.submit(() -> admitAfterBarrier(ready, user.getId(), request, key));
            Future<ReferenceIdeationResponse> right = executor.submit(() -> admitAfterBarrier(ready, user.getId(), request, key));
            var leftResponse = left.get(20, TimeUnit.SECONDS);
            var rightResponse = right.get(20, TimeUnit.SECONDS);

            assertThat(leftResponse.referenceIdeationId()).isEqualTo(rightResponse.referenceIdeationId());
            assertThat(leftResponse.status()).isEqualTo(com.java.bukae.project.entity.CommonReferenceAnalysisStatus.QUEUED);
            assertThat(rightResponse.status()).isEqualTo(com.java.bukae.project.entity.CommonReferenceAnalysisStatus.QUEUED);
        }

        var saved = commonRepository.findByUserIdAndIdempotencyKey(user.getId(), storedKey(key)).orElseThrow();
        assertThat(dispatchRepository.findByCommonAnalysisId(saved.getCommonAnalysisId())).isPresent();
        assertThat(lineageRepository.findByIdCommonAnalysisIdOrderByIdOrdinalAsc(saved.getCommonAnalysisId())).hasSize(2);
        assertThat(creditEventRepository.countByUserIdAndEventType(user.getId(), CreditEventType.RESERVATION)).isEqualTo(1L);
        assertThat(creditService.getBalance(user.getId())).isEqualTo(2_800L);
        verify(temporalGateway, times(1)).startWorkflow(any(), anyString());
    }

    @Test
    void insufficientCredits_rollsBackAdmissionAndDispatch() {
        User user = userRepository.saveAndFlush(User.builder()
                .email("ideation-insufficient-" + UUID.randomUUID() + "@example.com")
                .name("ideation-insufficient")
                .provider("test")
                .providerId("ideation-insufficient-" + UUID.randomUUID())
                .build());
        ReferenceAnalysis first = completedReference(user.getId(), "insufficient-a");
        ReferenceAnalysis second = completedReference(user.getId(), "insufficient-b");
        UUID consumedReference = UUID.randomUUID();
        creditLedgerService.reserve(user.getId(), 2_900L, "reservation:" + consumedReference,
                consumedReference, "consume test balance");
        creditLedgerService.settle(consumedReference, 2_900L);
        CreateReferenceIdeationRequest request = new CreateReferenceIdeationRequest(List.of(
                new CreateReferenceIdeationRequest.SourceSelection(first.getSourceId().toString(), first.getReferenceAnalysisId().toString()),
                new CreateReferenceIdeationRequest.SourceSelection(second.getSourceId().toString(), second.getReferenceAnalysisId().toString())));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> ideationService.admit(
                        user.getId(), request, "insufficient-key"))
                .isInstanceOf(com.java.bukae.exception.BusinessException.class)
                .satisfies(error -> assertThat(((com.java.bukae.exception.BusinessException) error).getErrorCode())
                        .isEqualTo(com.java.bukae.exception.ErrorCode.INSUFFICIENT_CREDIT));
        assertThat(commonRepository.findByUserIdAndIdempotencyKey(user.getId(), storedKey("insufficient-key"))).isEmpty();
        assertThat(creditEventRepository.countByUserIdAndEventType(user.getId(), CreditEventType.RESERVATION)).isEqualTo(1L);
    }

    @Test
    void failureRefundsAdmissionReservation_andDuplicateFailureDoesNotRefundAgain() {
        User user = userRepository.saveAndFlush(User.builder()
                .email("ideation-failure-" + UUID.randomUUID() + "@example.com")
                .name("ideation-failure")
                .provider("test")
                .providerId("ideation-failure-" + UUID.randomUUID())
                .build());
        ReferenceAnalysis first = completedReference(user.getId(), "failure-a");
        ReferenceAnalysis second = completedReference(user.getId(), "failure-b");
        CreateReferenceIdeationRequest request = new CreateReferenceIdeationRequest(List.of(
                new CreateReferenceIdeationRequest.SourceSelection(first.getSourceId().toString(), first.getReferenceAnalysisId().toString()),
                new CreateReferenceIdeationRequest.SourceSelection(second.getSourceId().toString(), second.getReferenceAnalysisId().toString())));
        ReferenceIdeationResponse admitted = ideationService.admit(user.getId(), request, "failure-key");
        String workflowId = "common-reference-analysis:" + admitted.referenceIdeationId();
        String requestHash = "failure-hash";
        var dispatch = dispatchRepository.findByCommonAnalysisId(admitted.referenceIdeationId()).orElseThrow();
        dispatch = dispatchRepository.findByCommonAnalysisId(admitted.referenceIdeationId()).orElseThrow();
        // The persisted request hash is authoritative for the callback fence.
        requestHash = dispatch.getRequestHash();
        String runId = "failure-run";
        dispatch.bindRunId(runId);
        dispatchRepository.saveAndFlush(dispatch);
        assertThat(creditService.getBalance(user.getId())).isEqualTo(2_800L);
        ideationService.recordIdeationFailure(user.getId(), admitted.referenceIdeationId(), "INTERNAL",
                workflowId, runId, requestHash);
        assertThat(creditService.getBalance(user.getId())).isEqualTo(3_000L);
        ideationService.recordIdeationFailure(user.getId(), admitted.referenceIdeationId(), "INTERNAL",
                workflowId, runId, requestHash);
        assertThat(creditService.getBalance(user.getId())).isEqualTo(3_000L);
    }

    private ReferenceIdeationResponse admitAfterBarrier(
            CyclicBarrier ready, UUID userId, CreateReferenceIdeationRequest request, String key) {
        try {
            ready.await(10, TimeUnit.SECONDS);
            return ideationService.admit(userId, request, key);
        } catch (Exception exception) {
            throw new RuntimeException(exception);
        }
    }

    @Test
    void paidCompletionKeepsReservedPriceAndConcurrentTitleCannotOverwriteTerminalResult() throws Exception {
        PaidFixture fixture = admitPaidFixture();
        UUID userId = fixture.user().getId();
        UUID id = fixture.response().referenceIdeationId();
        doReturn(350L).when(creditCostPolicy).referenceIdeationCost();
        assertThat(ideationService.admit(userId, fixture.request(), "paid-key").referenceIdeationId()).isEqualTo(id);
        var dispatch = dispatchRepository.findByCommonAnalysisId(id).orElseThrow();
        Map<String, Object> result = boundResult(fixture.response().sourceIds());
        CountDownLatch completedInsideTransaction = new CountDownLatch(1);
        CountDownLatch allowCommit = new CountDownLatch(1);
        HistoryMutationService history = new HistoryMutationService(projectRepository, referenceRepository,
                commonRepository, historyOperationRepository, new ObjectMapper());

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<?> completion = executor.submit(() -> new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
                ideationService.persistIdeationResult(userId, id, result, dispatch.getWorkflowId(),
                        dispatch.getLastRunId(), dispatch.getRequestHash());
                completedInsideTransaction.countDown();
                await(allowCommit);
            }));
            try {
                assertThat(completedInsideTransaction.await(10, TimeUnit.SECONDS)).isTrue();
                Future<?> mutation = executor.submit(() -> new TransactionTemplate(transactionManager).execute(tx ->
                        history.mutateSingle(userId, "COMMON", id.toString(),
                                new HistoryMutationRequest("새 제목", "HIDDEN"), "history-race")));
                assertThatThrownBy(() -> mutation.get(200, TimeUnit.MILLISECONDS))
                        .isInstanceOf(java.util.concurrent.TimeoutException.class);
                allowCommit.countDown();
                completion.get(10, TimeUnit.SECONDS);
                mutation.get(10, TimeUnit.SECONDS);
            } finally {
                allowCommit.countDown();
            }
        }
        var persisted = commonRepository.findByCommonAnalysisIdAndUserId(id, userId).orElseThrow();
        assertThat(persisted.getStatus()).isEqualTo(CommonReferenceAnalysisStatus.COMPLETED);
        assertThat(persisted.getResultPayload()).isNotNull();
        assertThat(persisted.getTitle()).isEqualTo("새 제목");
        ideationService.persistIdeationResult(userId, id, result, dispatch.getWorkflowId(),
                dispatch.getLastRunId(), dispatch.getRequestHash());
        ideationService.recordIdeationFailure(userId, id, "INTERNAL", dispatch.getWorkflowId(),
                dispatch.getLastRunId(), dispatch.getRequestHash());
        var event = creditEventRepository.findByReferenceIdAndEventType(id, CreditEventType.RESERVATION).orElseThrow();
        assertThat(event.getRequestedAmount()).isEqualTo(200L);
        assertThat(event.getCommittedAmount()).isEqualTo(200L);
        assertThat(event.getReleasedAmount()).isZero();
        assertThat(creditService.getBalance(userId)).isEqualTo(2_800L);
    }

    @Test
    void previouslyRefundedReservationCannotCompleteAnAnalyzingIdeation() throws Exception {
        PaidFixture fixture = admitPaidFixture();
        UUID id = fixture.response().referenceIdeationId();
        var dispatch = dispatchRepository.findByCommonAnalysisId(id).orElseThrow();
        creditService.refundCredit(id);
        assertThatThrownBy(() -> ideationService.persistIdeationResult(fixture.user().getId(), id,
                boundResult(fixture.response().sourceIds()), dispatch.getWorkflowId(),
                dispatch.getLastRunId(), dispatch.getRequestHash()))
                .isInstanceOfSatisfying(com.java.bukae.exception.BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(com.java.bukae.exception.ErrorCode.PAYMENT_STATE_CONFLICT));
        assertThat(commonRepository.findByCommonAnalysisIdAndUserId(id, fixture.user().getId()).orElseThrow().getStatus())
                .isEqualTo(CommonReferenceAnalysisStatus.ANALYZING);
        assertThat(creditService.getBalance(fixture.user().getId())).isEqualTo(3_000L);
    }

    private PaidFixture admitPaidFixture() {
        User user = userRepository.saveAndFlush(User.builder().email(UUID.randomUUID() + "@example.com")
                .name("paid-ideation").provider("test").providerId(UUID.randomUUID().toString()).build());
        ReferenceAnalysis first = completedReference(user.getId(), "paid-a");
        ReferenceAnalysis second = completedReference(user.getId(), "paid-b");
        CreateReferenceIdeationRequest request = new CreateReferenceIdeationRequest(List.of(
                new CreateReferenceIdeationRequest.SourceSelection(first.getSourceId().toString(), first.getReferenceAnalysisId().toString()),
                new CreateReferenceIdeationRequest.SourceSelection(second.getSourceId().toString(), second.getReferenceAnalysisId().toString())));
        given(temporalGateway.startWorkflow(any(), anyString())).willAnswer(invocation ->
                ProjectWorkflowStartResult.started(invocation.getArgument(1, String.class), "paid-run"));
        ReferenceIdeationResponse response = ideationService.admit(user.getId(), request, "paid-key");
        var analysis = commonRepository.findByCommonAnalysisIdAndUserId(response.referenceIdeationId(), user.getId()).orElseThrow();
        analysis.markAnalyzing();
        commonRepository.saveAndFlush(analysis);
        return new PaidFixture(user, request, response);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> boundResult(List<UUID> ids) throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        try (var input = getClass().getResourceAsStream("/contracts/reference-ideation-internal-v1/fixtures/result-bound-valid.json")) {
            ObjectNode result = (ObjectNode) mapper.readTree(input);
            for (int index = 0; index < 2; index++) {
                ObjectNode transfer = (ObjectNode) result.path("ideas").get(index);
                transfer.put("topicSourceId", ids.get(index).toString());
                transfer.put("styleSourceId", ids.get(1 - index).toString());
            }
            return mapper.convertValue(result, Map.class);
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("concurrency barrier timed out");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        }
    }

    private record PaidFixture(User user, CreateReferenceIdeationRequest request, ReferenceIdeationResponse response) {}

    private ReferenceAnalysis completedReference(UUID userId, String suffix) {
        ReferenceAnalysis analysis = referenceRepository.saveAndFlush(ReferenceAnalysis.create(
                userId, UUID.randomUUID(), "https://example.com/" + suffix, "YOUTUBE", suffix,
                suffix, null, "reference-race-" + suffix + "-" + UUID.randomUUID(), Set.of()));
        analysis.complete(Map.of("videoSummary", Map.of(
                "content", "콘텐츠 " + suffix,
                "flow", "흐름 " + suffix,
                "threeLineSummary", List.of("첫째", "둘째", "셋째"))));
        return referenceRepository.saveAndFlush(analysis);
    }

    private String storedKey(String rawKey) {
        try {
            return "reference-ideation∷" + java.util.HexFormat.of().formatHex(
                    java.security.MessageDigest.getInstance("SHA-256")
                            .digest(rawKey.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
