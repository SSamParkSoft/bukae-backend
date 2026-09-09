package com.java.bukae.project.persistence;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.config.JpaConfig;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.dto.request.ReferenceArtifactUnlockRequest;
import com.java.bukae.project.entity.CommonReferenceAnalysis;
import com.java.bukae.project.entity.CommonReferenceAnalysisStatus;
import com.java.bukae.project.ideation.ReferenceIdeationContractValidator;
import com.java.bukae.project.ideation.ReferenceIdeationArtifactUnlockService;
import com.java.bukae.project.ideation.ReferenceIdeationArtifactUnlockResponse;
import com.java.bukae.project.repository.CommonReferenceAnalysisRepository;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.credit.CreditEventType;
import com.java.bukae.user.config.CreditProperties;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.credit.CreditEventRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.billing.CreditPolicyCatalogV1;
import com.java.bukae.user.service.credit.BetaCreditGrantService;
import com.java.bukae.user.service.credit.CreditAccountQueryService;
import com.java.bukae.user.service.credit.CreditCostPolicy;
import com.java.bukae.user.service.credit.CreditGrantService;
import com.java.bukae.user.service.credit.CreditLedgerService;
import com.java.bukae.user.service.credit.CreditReservationService;
import com.java.bukae.user.service.credit.CreditService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase.Replace;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("postgres")
@DataJpaTest(showSql = false)
@ActiveProfiles("test")
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = Replace.NONE)
@EnableConfigurationProperties(CreditProperties.class)
@Import({
        JpaConfig.class,
        ReferenceIdeationArtifactUnlockService.class,
        ReferenceIdeationContractValidator.class,
        CreditPolicyCatalogV1.class,
        CreditCostPolicy.class,
        CreditService.class,
        CreditLedgerService.class,
        CreditReservationService.class,
        CreditGrantService.class,
        BetaCreditGrantService.class,
        AccountLifecycleFence.class
})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Timeout(value = 30, unit = TimeUnit.SECONDS)
class ReferenceIdeationArtifactUnlockPostgresTest {

    private static final String FIXTURE = "/contracts/reference-ideation-internal-v1/fixtures/result-bound-valid.json";
    private static final UUID TOPIC_SOURCE_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID STYLE_SOURCE_ID = UUID.fromString("22222222-2222-4222-8222-222222222222");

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
    }

    @Autowired private UserRepository userRepository;
    @Autowired private CommonReferenceAnalysisRepository analysisRepository;
    @Autowired private ReferenceIdeationArtifactUnlockService unlockService;
    @Autowired private CreditLedgerService creditLedgerService;
    @Autowired private CreditService creditService;
    @Autowired private CreditEventRepository creditEventRepository;
    @Autowired private PlatformTransactionManager transactionManager;

    // CreditService only needs getBalance here; charging remains real through CreditLedgerService.
    @MockitoBean private CreditAccountQueryService creditAccountQueryService;

    @Test
    void promptAndReport_areIndependentAndUseFixtureBoundIdeation() {
        User user = createUser();
        CommonReferenceAnalysis analysis = completedIdeation(user.getId(), "independent");
        String promptKey = "ideation-prompt-" + UUID.randomUUID();
        String reportKey = "ideation-report-" + UUID.randomUUID();

        ReferenceIdeationArtifactUnlockResponse prompt = unlockService.unlockArtifact(
                user.getId(), analysis.getCommonAnalysisId(), unlock(ReferenceArtifactUnlockRequest.ArtifactType.PROMPT),
                promptKey);
        ReferenceIdeationArtifactUnlockResponse report = unlockService.unlockArtifact(
                user.getId(), analysis.getCommonAnalysisId(), unlock(ReferenceArtifactUnlockRequest.ArtifactType.REPORT),
                reportKey);

        assertThat(prompt.referenceIdeationId()).isEqualTo(analysis.getCommonAnalysisId());
        assertThat(prompt.artifactType()).isEqualTo(ReferenceArtifactUnlockRequest.ArtifactType.PROMPT);
        assertThat(prompt.chargedNow()).isTrue();
        assertThat(prompt.chargedCredits()).isEqualTo(200L);
        assertThat(prompt.remainingBalance()).isEqualTo(2_800L);
        assertThat(prompt.promptUnlocked()).isTrue();
        assertThat(prompt.reportUnlocked()).isFalse();

        assertThat(report.chargedNow()).isTrue();
        assertThat(report.chargedCredits()).isEqualTo(100L);
        assertThat(report.remainingBalance()).isEqualTo(2_700L);
        assertThat(report.promptUnlocked()).isTrue();
        assertThat(report.reportUnlocked()).isTrue();

        assertThat(creditEventRepository.countByUserIdAndEventType(user.getId(), CreditEventType.RESERVATION))
                .isEqualTo(2L);
        assertThat(creditEventRepository.findByIdempotencyKey(promptKey).orElseThrow().getDescription())
                .isEqualTo("Reference ideation artifact unlock: PROMPT");
        assertThat(creditEventRepository.findByIdempotencyKey(reportKey).orElseThrow().getDescription())
                .isEqualTo("Reference ideation artifact unlock: REPORT");
        CommonReferenceAnalysis saved = analysisRepository.findById(analysis.getCommonAnalysisId()).orElseThrow();
        assertThat(saved.getStatus()).isEqualTo(CommonReferenceAnalysisStatus.COMPLETED);
        assertThat(saved.getPromptUnlockedAt()).isNotNull();
        assertThat(saved.getReportUnlockedAt()).isNotNull();
    }

    @Test
    void concurrentSameKeyThenNewKey_forSameArtifact_chargeExactlyOnce() throws Exception {
        User user = createUser();
        CommonReferenceAnalysis analysis = completedIdeation(user.getId(), "race");
        CyclicBarrier ready = new CyclicBarrier(2);
        String sharedKey = "ideation-race-" + UUID.randomUUID();

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<ReferenceIdeationArtifactUnlockResponse> first = executor.submit(() -> unlockAfterBarrier(
                    ready, user.getId(), analysis.getCommonAnalysisId(), sharedKey));
            Future<ReferenceIdeationArtifactUnlockResponse> second = executor.submit(() -> unlockAfterBarrier(
                    ready, user.getId(), analysis.getCommonAnalysisId(), sharedKey));

            ReferenceIdeationArtifactUnlockResponse left = first.get(20, TimeUnit.SECONDS);
            ReferenceIdeationArtifactUnlockResponse right = second.get(20, TimeUnit.SECONDS);
            assertThat(List.of(left, right)).allMatch(response -> response.unlocked());
            assertThat(List.of(left, right)).extracting(ReferenceIdeationArtifactUnlockResponse::chargedNow)
                    .containsExactlyInAnyOrder(true, false);
            assertThat(List.of(left, right)).extracting(ReferenceIdeationArtifactUnlockResponse::idempotentReplay)
                    .containsExactlyInAnyOrder(false, true);
            assertThat(List.of(left, right)).extracting(ReferenceIdeationArtifactUnlockResponse::remainingBalance)
                    .containsExactlyInAnyOrder(2_800L, 2_800L);
        }

        ReferenceIdeationArtifactUnlockResponse newKey = unlockService.unlockArtifact(
                user.getId(), analysis.getCommonAnalysisId(), unlock(ReferenceArtifactUnlockRequest.ArtifactType.PROMPT),
                "ideation-race-new-" + UUID.randomUUID());
        assertThat(newKey.chargedNow()).isFalse();
        assertThat(newKey.idempotentReplay()).isTrue();
        assertThat(newKey.remainingBalance()).isEqualTo(2_800L);

        assertThat(creditEventRepository.countByUserIdAndEventType(user.getId(), CreditEventType.RESERVATION))
                .isEqualTo(1L);
        var event = creditEventRepository.findByReferenceIdAndEventType(
                artifactReferenceId(analysis.getCommonAnalysisId(), ReferenceArtifactUnlockRequest.ArtifactType.PROMPT),
                CreditEventType.RESERVATION).orElseThrow();
        assertThat(event.getIdempotencyKey()).isEqualTo(sharedKey);
        assertThat(event.getDescription()).isEqualTo("Reference ideation artifact unlock: PROMPT");
    }

    @Test
    void concurrentDifferentKeys_forSameArtifact_chargeExactlyOnce() throws Exception {
        User user = createUser();
        CommonReferenceAnalysis analysis = completedIdeation(user.getId(), "different-key-race");
        CyclicBarrier ready = new CyclicBarrier(2);

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<ReferenceIdeationArtifactUnlockResponse> first = executor.submit(() -> unlockAfterBarrier(
                    ready, user.getId(), analysis.getCommonAnalysisId(), "ideation-new-key-a-" + UUID.randomUUID()));
            Future<ReferenceIdeationArtifactUnlockResponse> second = executor.submit(() -> unlockAfterBarrier(
                    ready, user.getId(), analysis.getCommonAnalysisId(), "ideation-new-key-b-" + UUID.randomUUID()));

            ReferenceIdeationArtifactUnlockResponse left = first.get(20, TimeUnit.SECONDS);
            ReferenceIdeationArtifactUnlockResponse right = second.get(20, TimeUnit.SECONDS);
            assertThat(List.of(left, right)).allMatch(response -> response.unlocked());
            assertThat(List.of(left, right)).extracting(ReferenceIdeationArtifactUnlockResponse::chargedNow)
                    .containsExactlyInAnyOrder(true, false);
            assertThat(List.of(left, right)).extracting(ReferenceIdeationArtifactUnlockResponse::remainingBalance)
                    .containsExactlyInAnyOrder(2_800L, 2_800L);
        }

        assertThat(creditEventRepository.countByUserIdAndEventType(user.getId(), CreditEventType.RESERVATION))
                .isEqualTo(1L);
    }

    @Test
    void downstreamRollback_afterRealCharge_leavesWalletAndEntitlementUnchanged() {
        User user = createUser();
        CommonReferenceAnalysis analysis = completedIdeation(user.getId(), "downstream-rollback");
        String key = "ideation-downstream-rollback-" + UUID.randomUUID();
        long balanceBefore = creditService.getBalance(user.getId());

        assertThatThrownBy(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            ReferenceIdeationArtifactUnlockResponse response = unlockService.unlockArtifact(
                    user.getId(), analysis.getCommonAnalysisId(),
                    unlock(ReferenceArtifactUnlockRequest.ArtifactType.PROMPT), key);
            assertThat(response.chargedNow()).isTrue();
            assertThat(response.chargedCredits()).isEqualTo(200L);
            assertThat(response.remainingBalance()).isEqualTo(2_800L);
            throw new IllegalStateException("downstream failure");
        })).isInstanceOf(IllegalStateException.class).hasMessage("downstream failure");

        assertThat(creditService.getBalance(user.getId())).isEqualTo(balanceBefore);
        assertThat(creditEventRepository.findByIdempotencyKey(key)).isEmpty();
        assertThat(creditEventRepository.countByUserIdAndEventType(user.getId(), CreditEventType.RESERVATION))
                .isZero();
        CommonReferenceAnalysis saved = analysisRepository.findById(analysis.getCommonAnalysisId()).orElseThrow();
        assertThat(saved.getPromptUnlockedAt()).isNull();
        assertThat(saved.getReportUnlockedAt()).isNull();
    }

    @Test
    void insufficientBalance_rollsBackReservationAndEntitlement() {
        User user = createUser();
        CommonReferenceAnalysis analysis = completedIdeation(user.getId(), "insufficient");
        UUID consumedReference = UUID.randomUUID();
        creditLedgerService.reserve(user.getId(), 2_900L, "reservation:" + consumedReference,
                consumedReference, "consume test balance");
        creditLedgerService.settle(consumedReference, 2_900L);

        assertThatThrownBy(() -> unlockService.unlockArtifact(
                user.getId(), analysis.getCommonAnalysisId(), unlock(ReferenceArtifactUnlockRequest.ArtifactType.PROMPT),
                "ideation-insufficient-" + UUID.randomUUID()))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode())
                .isEqualTo(ErrorCode.INSUFFICIENT_CREDIT);

        CommonReferenceAnalysis saved = analysisRepository.findById(analysis.getCommonAnalysisId()).orElseThrow();
        assertThat(saved.getPromptUnlockedAt()).isNull();
        assertThat(saved.getReportUnlockedAt()).isNull();
        assertThat(creditEventRepository.countByUserIdAndEventType(user.getId(), CreditEventType.RESERVATION))
                .isEqualTo(1L);
    }

    @Test
    void sameKey_forDifferentArtifactOrIdeation_failsClosed() {
        User user = createUser();
        CommonReferenceAnalysis first = completedIdeation(user.getId(), "conflict-first");
        CommonReferenceAnalysis second = completedIdeation(user.getId(), "conflict-second");
        String key = "ideation-conflict-" + UUID.randomUUID();

        unlockService.unlockArtifact(user.getId(), first.getCommonAnalysisId(),
                unlock(ReferenceArtifactUnlockRequest.ArtifactType.PROMPT), key);

        assertThatThrownBy(() -> unlockService.unlockArtifact(user.getId(), first.getCommonAnalysisId(),
                unlock(ReferenceArtifactUnlockRequest.ArtifactType.REPORT), key))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode())
                .isEqualTo(ErrorCode.CREDIT_IDEMPOTENCY_CONFLICT);
        assertThatThrownBy(() -> unlockService.unlockArtifact(user.getId(), second.getCommonAnalysisId(),
                unlock(ReferenceArtifactUnlockRequest.ArtifactType.PROMPT), key))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode())
                .isEqualTo(ErrorCode.CREDIT_IDEMPOTENCY_CONFLICT);

        assertThat(creditEventRepository.countByUserIdAndEventType(user.getId(), CreditEventType.RESERVATION))
                .isEqualTo(1L);
        assertThat(analysisRepository.findById(second.getCommonAnalysisId()).orElseThrow().getPromptUnlockedAt())
                .isNull();
    }

    private ReferenceIdeationArtifactUnlockResponse unlockAfterBarrier(
            CyclicBarrier ready, UUID userId, UUID analysisId, String key) {
        try {
            ready.await(10, TimeUnit.SECONDS);
            return unlockService.unlockArtifact(userId, analysisId,
                    unlock(ReferenceArtifactUnlockRequest.ArtifactType.PROMPT), key);
        } catch (Exception exception) {
            throw new RuntimeException(exception);
        }
    }

    private User createUser() {
        return userRepository.saveAndFlush(User.builder()
                .email("ideation-unlock-" + UUID.randomUUID() + "@example.com")
                .name("ideation-unlock")
                .provider("test")
                .providerId("ideation-unlock-" + UUID.randomUUID())
                .build());
    }

    private CommonReferenceAnalysis completedIdeation(UUID userId, String suffix) {
        Map<String, Object> result = readFixture();
        List<UUID> sourceIds = List.of(TOPIC_SOURCE_ID, STYLE_SOURCE_ID);
        CommonReferenceAnalysis analysis = CommonReferenceAnalysis.createReferenceIdeation(
                userId, sourceIds, "ideation-unlock-" + suffix + "-" + UUID.randomUUID());
        analysis.complete(result);
        return analysisRepository.saveAndFlush(analysis);
    }

    private Map<String, Object> readFixture() {
        try (InputStream stream = getClass().getResourceAsStream(FIXTURE)) {
            if (stream == null) {
                throw new IllegalStateException("Missing fixture: " + FIXTURE);
            }
            return new ObjectMapper().readValue(stream, new TypeReference<>() { });
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot read fixture: " + FIXTURE, exception);
        }
    }

    private static ReferenceArtifactUnlockRequest unlock(ReferenceArtifactUnlockRequest.ArtifactType artifactType) {
        return new ReferenceArtifactUnlockRequest(artifactType);
    }

    private static UUID artifactReferenceId(UUID analysisId, ReferenceArtifactUnlockRequest.ArtifactType artifactType) {
        return UUID.nameUUIDFromBytes(("reference-ideation-artifact:v1:" + analysisId + ":" + artifactType.name())
                .getBytes(StandardCharsets.UTF_8));
    }
}
