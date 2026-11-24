package com.java.bukae.user.service.plan;

import com.java.bukae.config.JpaConfig;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.dto.plan.BetaTrial;
import com.java.bukae.user.entity.account.Role;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.plan.*;
import com.java.bukae.user.entity.subscription.ProductCode;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.plan.PlanOperationRepository;
import com.java.bukae.user.repository.plan.PlanResourceGrantRepository;
import com.java.bukae.user.repository.plan.PlanSubscriptionLockRepository;
import com.java.bukae.user.repository.plan.ProGiftGrantRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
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
import org.springframework.jdbc.core.JdbcTemplate;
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
import java.time.ZoneOffset;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;

@Tag("postgres")
@DataJpaTest
@ActiveProfiles("test")
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaConfig.class, AccountLifecycleFence.class, PlanAccessService.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Timeout(value = 20, unit = TimeUnit.SECONDS)
class PlanAccessServicePostgresTest {
    private static final Instant NOW = Instant.parse("2026-09-15T03:00:00Z");
    private static final LocalDateTime NOW_SEOUL = LocalDateTime.ofInstant(NOW, ZoneOffset.ofHours(9));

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

    @Autowired PlanAccessService service;
    @Autowired UserRepository users;
    @Autowired PlanOperationRepository operations;
    @Autowired PlanResourceGrantRepository grants;
    @Autowired PlanSubscriptionLockRepository subscriptions;
    @Autowired ProGiftGrantRepository gifts;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean CurrentSubscriptionStateService subscriptionStateService;
    @MockitoBean Clock applicationClock;

    private UUID userId;

    @BeforeEach
    void setUp() {
        operations.deleteAll();
        grants.deleteAll();
        gifts.deleteAll();
        subscriptions.deleteAll();
        users.deleteAll();
        User user = users.saveAndFlush(User.builder()
                .email(UUID.randomUUID() + "@example.com")
                .name("plan-test")
                .provider("test")
                .providerId(UUID.randomUUID().toString())
                .roles(Set.of(Role.USER))
                .betaTrialEligible(true)
                .build());
        userId = user.getId();
        given(applicationClock.instant()).willReturn(NOW);
        given(subscriptionStateService.state(userId, LocalDateTime.ofInstant(NOW, ZoneOffset.ofHours(9))))
                .willReturn(CurrentSubscriptionState.BETA);
    }

    @Test
    void threeConcurrentAdmissionsReserveOnlyTwoBetaSlots() throws Exception {
        var pool = Executors.newFixedThreadPool(3);
        var start = new CyclicBarrier(3);
        try {
            Callable<Boolean> admission = () -> {
                start.await();
                try {
                    UUID id = UUID.randomUUID();
                    service.admit(userId, PlanOperationType.REFERENCE_ANALYSIS, id,
                            PlanResourceType.REFERENCE_ANALYSIS, id, false);
                    return true;
                } catch (BusinessException exception) {
                    assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.BETA_TRIAL_EXHAUSTED);
                    return false;
                }
            };

            var results = pool.invokeAll(java.util.List.of(admission, admission, admission));
            int successes = 0;
            for (var result : results) if (result.get()) successes++;

            assertThat(successes).isEqualTo(2);
            assertThat(service.trial(userId)).isEqualTo(new BetaTrial(2, 0, 2, 0));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void failedSlotIsReleasedAndLateSuccessDoesNotConsumeIt() {
        UUID failed = UUID.randomUUID();
        service.admit(userId, PlanOperationType.REFERENCE_ANALYSIS, failed,
                PlanResourceType.REFERENCE_ANALYSIS, failed, false);

        service.fail(userId, failed);
        assertThatThrownBy(() -> service.complete(userId, failed))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode())
                .isEqualTo(ErrorCode.PLAN_OPERATION_CONFLICT);

        assertThat(service.trial(userId)).isEqualTo(new BetaTrial(2, 0, 0, 2));
        assertThat(operations.findByOperationId(failed).orElseThrow().getStatus())
                .isEqualTo(PlanOperationStatus.FAILED);
        assertThatThrownBy(() -> service.admit(userId, PlanOperationType.REFERENCE_ANALYSIS, failed,
                PlanResourceType.REFERENCE_ANALYSIS, failed, false))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode())
                .isEqualTo(ErrorCode.PLAN_OPERATION_CONFLICT);
    }

    @Test
    void duplicateSuccessCountsOnce() {
        UUID operationId = UUID.randomUUID();
        service.admit(userId, PlanOperationType.REFERENCE_ANALYSIS, operationId,
                PlanResourceType.REFERENCE_ANALYSIS, operationId, false);

        service.complete(userId, operationId);
        service.complete(userId, operationId);

        assertThat(service.trial(userId)).isEqualTo(new BetaTrial(2, 1, 0, 1));
    }

    @Test
    void ineligibleReturningAccountHasNoBetaSlots() {
        User user = users.findById(userId).orElseThrow();
        user.markBetaTrialIneligible();
        users.saveAndFlush(user);

        assertThat(service.trial(userId)).isEqualTo(new BetaTrial(2, 0, 0, 0));
        assertThatThrownBy(() -> service.admit(userId, PlanOperationType.REFERENCE_ANALYSIS, UUID.randomUUID(),
                PlanResourceType.REFERENCE_ANALYSIS, UUID.randomUUID(), false))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode())
                .isEqualTo(ErrorCode.BETA_TRIAL_EXHAUSTED);
    }

    @Test
    void historicalGrantAllowsArtifactAndIdempotencyKeyCannotChangeAction() {
        UUID resourceId = UUID.randomUUID();
        grants.saveAndFlush(PlanResourceGrant.builder()
                .userId(userId)
                .resourceType(PlanResourceType.REFERENCE_ANALYSIS)
                .resourceId(resourceId)
                .sourceSubscriptionId(UUID.randomUUID())
                .grantedAt(LocalDateTime.ofInstant(NOW.minusSeconds(86_400), ZoneOffset.ofHours(9)))
                .build());

        service.recordArtifactUse(userId, PlanResourceType.REFERENCE_ANALYSIS, resourceId,
                PlanOperationType.PROMPT_COPY, "artifact-key");
        service.recordArtifactUse(userId, PlanResourceType.REFERENCE_ANALYSIS, resourceId,
                PlanOperationType.PROMPT_COPY, "artifact-key");

        assertThat(operations.findByUserIdAndIdempotencyKey(userId, "artifact-key")).isPresent();
        assertThatThrownBy(() -> service.recordArtifactUse(userId, PlanResourceType.REFERENCE_ANALYSIS, resourceId,
                PlanOperationType.PDF_DOWNLOAD, "artifact-key"))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode())
                .isEqualTo(ErrorCode.PLAN_OPERATION_CONFLICT);
    }

    @Test
    void paidAtBoundaryDisqualifiesRefundEvenWhenOperationFailed() {
        UUID subscriptionId = UUID.randomUUID();
        LocalDateTime paidAt = LocalDateTime.ofInstant(NOW, ZoneOffset.ofHours(9));
        operations.saveAndFlush(PlanOperation.builder()
                .operationId(UUID.randomUUID())
                .userId(userId)
                .operationType(PlanOperationType.GENERATION)
                .resourceType(PlanResourceType.PROJECT)
                .resourceId(UUID.randomUUID())
                .status(PlanOperationStatus.FAILED)
                .accessBasis(PlanAccessBasis.PRO)
                .subscriptionId(subscriptionId)
                .admittedAt(paidAt)
                .completedAt(paidAt.plusSeconds(1))
                .build());

        assertThat(service.hasRefundDisqualifyingUse(subscriptionId, paidAt)).isTrue();
        // PostgreSQL timestamp(6) stores microseconds; exercise the next representable instant.
        assertThat(service.hasRefundDisqualifyingUse(subscriptionId, paidAt.plusNanos(1_000))).isFalse();
    }

    @Test
    void artifactRetryAfterExpiryReusesPaidOperationAndRetainedGrant() {
        UUID resourceId = UUID.randomUUID();
        UUID subscriptionId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.ofInstant(NOW, ZoneOffset.ofHours(9));
        LocalDateTime expiry = now.plusSeconds(1);
        subscriptions.saveAndFlush(Subscription.builder()
                .subscriptionId(subscriptionId).userId(userId)
                .productCode(ProductCode.PRO_MONTHLY).status(SubscriptionStatus.ACTIVE)
                .serviceStartAt(now.minusMonths(1)).serviceEndAt(expiry)
                .totalPriceKrw(15_900L).termMonths(1).policyVersion("unlimited-v1").build());
        given(subscriptionStateService.state(userId, now)).willReturn(CurrentSubscriptionState.PRO);

        service.recordArtifactUse(userId, PlanResourceType.REFERENCE_ANALYSIS, resourceId,
                PlanOperationType.PDF_DOWNLOAD, "expiry-retry");
        UUID recordedId = operations.findByUserIdAndIdempotencyKey(userId, "expiry-retry")
                .orElseThrow().getPlanOperationId();
        given(applicationClock.instant()).willReturn(NOW.plusSeconds(1));
        given(subscriptionStateService.state(userId, expiry)).willReturn(CurrentSubscriptionState.BETA);

        service.recordArtifactUse(userId, PlanResourceType.REFERENCE_ANALYSIS, resourceId,
                PlanOperationType.PDF_DOWNLOAD, "expiry-retry");

        assertThat(operations.count()).isEqualTo(1L);
        PlanOperation recorded = operations.findByUserIdAndIdempotencyKey(userId, "expiry-retry").orElseThrow();
        assertThat(recorded.getPlanOperationId()).isEqualTo(recordedId);
        assertThat(recorded.getSubscriptionId()).isEqualTo(subscriptionId);
        assertThat(recorded.getAdmittedAt()).isEqualTo(now);
        assertThat(service.canUseProResource(userId, PlanResourceType.REFERENCE_ANALYSIS, resourceId)).isTrue();
    }

    @Test
    void oldBillingCycleArtifactKeyCannotBypassCurrentSubscriptionUse() {
        UUID resourceId = UUID.randomUUID();
        UUID oldSubscriptionId = UUID.randomUUID();
        UUID currentSubscriptionId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.ofInstant(NOW, ZoneOffset.ofHours(9));
        subscriptions.saveAndFlush(Subscription.builder()
                .subscriptionId(currentSubscriptionId)
                .userId(userId)
                .productCode(ProductCode.PRO_MONTHLY)
                .status(SubscriptionStatus.ACTIVE)
                .serviceStartAt(now.minusDays(1))
                .serviceEndAt(now.plusMonths(1))
                .totalPriceKrw(15_900L)
                .termMonths(1)
                .policyVersion("unlimited-v1")
                .build());
        operations.saveAndFlush(PlanOperation.builder()
                .userId(userId)
                .operationType(PlanOperationType.PROMPT_COPY)
                .resourceType(PlanResourceType.REFERENCE_ANALYSIS)
                .resourceId(resourceId)
                .status(PlanOperationStatus.SUCCEEDED)
                .accessBasis(PlanAccessBasis.PRO)
                .subscriptionId(oldSubscriptionId)
                .idempotencyKey("old-cycle-key")
                .admittedAt(now.minusMonths(1))
                .completedAt(now.minusMonths(1))
                .build());
        given(subscriptionStateService.state(userId, now)).willReturn(CurrentSubscriptionState.PRO);

        assertThatThrownBy(() -> service.recordArtifactUse(userId, PlanResourceType.REFERENCE_ANALYSIS, resourceId,
                PlanOperationType.PROMPT_COPY, "old-cycle-key"))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode())
                .isEqualTo(ErrorCode.PLAN_OPERATION_CONFLICT);
        assertThat(service.hasRefundDisqualifyingUse(currentSubscriptionId, now.minusDays(1))).isFalse();
    }

    @Test
    void currentProUseOfHistoricalGrantIsChargedToCurrentSubscription() {
        UUID resourceId = UUID.randomUUID();
        UUID currentSubscriptionId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.ofInstant(NOW, ZoneOffset.ofHours(9));
        subscriptions.saveAndFlush(Subscription.builder()
                .subscriptionId(currentSubscriptionId)
                .userId(userId)
                .productCode(ProductCode.PRO_MONTHLY)
                .status(SubscriptionStatus.ACTIVE)
                .serviceStartAt(now.minusDays(1))
                .serviceEndAt(now.plusMonths(1))
                .totalPriceKrw(15_900L)
                .termMonths(1)
                .policyVersion("unlimited-v1")
                .build());
        grants.saveAndFlush(PlanResourceGrant.builder()
                .userId(userId)
                .resourceType(PlanResourceType.REFERENCE_ANALYSIS)
                .resourceId(resourceId)
                .sourceSubscriptionId(UUID.randomUUID())
                .grantedAt(now.minusMonths(1))
                .build());
        given(subscriptionStateService.state(userId, now)).willReturn(CurrentSubscriptionState.PRO);

        service.recordArtifactUse(userId, PlanResourceType.REFERENCE_ANALYSIS, resourceId,
                PlanOperationType.PDF_DOWNLOAD, "current-cycle-key");

        PlanOperation use = operations.findByUserIdAndIdempotencyKey(userId, "current-cycle-key").orElseThrow();
        assertThat(use.getAccessBasis()).isEqualTo(PlanAccessBasis.PRO);
        assertThat(use.getSubscriptionId()).isEqualTo(currentSubscriptionId);
        assertThat(service.hasRefundDisqualifyingUse(currentSubscriptionId, now)).isTrue();
    }

    @Test
    void recoveryPendingBlocksArtifactReplay() {
        UUID resourceId = UUID.randomUUID();
        grants.saveAndFlush(PlanResourceGrant.builder()
                .userId(userId)
                .resourceType(PlanResourceType.REFERENCE_ANALYSIS)
                .resourceId(resourceId)
                .sourceSubscriptionId(UUID.randomUUID())
                .grantedAt(LocalDateTime.ofInstant(NOW.minusSeconds(86_400), ZoneOffset.ofHours(9)))
                .build());
        service.recordArtifactUse(userId, PlanResourceType.REFERENCE_ANALYSIS, resourceId,
                PlanOperationType.PROMPT_COPY, "pending-replay-key");
        LocalDateTime now = LocalDateTime.ofInstant(NOW, ZoneOffset.ofHours(9));
        given(subscriptionStateService.state(userId, now)).willReturn(CurrentSubscriptionState.RECOVERY_PENDING);

        assertThatThrownBy(() -> service.recordArtifactUse(userId, PlanResourceType.REFERENCE_ANALYSIS, resourceId,
                PlanOperationType.PROMPT_COPY, "pending-replay-key"))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode())
                .isEqualTo(ErrorCode.PLAN_ACCESS_PENDING);
    }

    @Test
    void giftAccessLeavesDurableGrantsAndReplaysAfterExpiry() {
        LocalDateTime expiry = NOW_SEOUL.plusMonths(1);
        ProGiftGrant gift = gift(NOW_SEOUL, expiry);
        UUID sourceId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();
        UUID opId = UUID.randomUUID();
        service.admit(userId, PlanOperationType.GENERATION, opId, PlanResourceType.PROJECT, sourceId, false);
        service.inheritProAccess(userId, PlanResourceType.PROJECT, sourceId, PlanResourceType.PROJECT, targetId);
        service.recordArtifactUse(userId, PlanResourceType.PROJECT, targetId, PlanOperationType.PDF_DOWNLOAD, "gift");

        given(applicationClock.instant()).willReturn(expiry.toInstant(ZoneOffset.ofHours(9)));
        given(subscriptionStateService.state(userId, expiry)).willReturn(CurrentSubscriptionState.BETA);
        service.admit(userId, PlanOperationType.GENERATION, opId, PlanResourceType.PROJECT, sourceId, false);
        service.complete(userId, opId);
        service.recordArtifactUse(userId, PlanResourceType.PROJECT, targetId, PlanOperationType.PDF_DOWNLOAD, "gift");

        assertThat(service.canUseProResource(userId, PlanResourceType.PROJECT, targetId)).isTrue();
        assertThat(service.canUseProResource(userId, PlanResourceType.PROJECT, UUID.randomUUID())).isFalse();
        assertThat(operations.findByOperationId(opId).orElseThrow())
                .extracting(PlanOperation::getStatus, PlanOperation::getAccessBasis,
                        PlanOperation::getGiftGrantId, PlanOperation::getSubscriptionId)
                .containsExactly(PlanOperationStatus.SUCCEEDED, PlanAccessBasis.GIFT, gift.getId(), null);
        assertThat(operations.findByUserIdAndIdempotencyKey(userId, "gift").orElseThrow())
                .extracting(PlanOperation::getAccessBasis, PlanOperation::getGiftGrantId, PlanOperation::getSubscriptionId)
                .containsExactly(PlanAccessBasis.GIFT, gift.getId(), null);
        assertThat(operations.count()).isEqualTo(2);
        assertThat(grants.findAll()).hasSize(2).allSatisfy(grant -> {
            assertThat(grant.getSourceGiftGrantId()).isEqualTo(gift.getId());
            assertThat(grant.getSourceSubscriptionId()).isNull();
        });
        assertThat(service.trial(userId)).isEqualTo(new BetaTrial(2, 0, 0, 2));
    }

    @Test
    void recoveryPendingBlocksActiveGiftAndFutureGiftDoesNotGrantEarlyAccess() {
        LocalDateTime startsAt = NOW_SEOUL.plusDays(1);
        gift(startsAt, startsAt.plusMonths(1));
        UUID resourceId = UUID.randomUUID();
        assertThat(service.canUseProResource(userId, PlanResourceType.PROJECT, resourceId)).isFalse();

        given(applicationClock.instant()).willReturn(NOW.plusSeconds(86_400));
        given(subscriptionStateService.state(userId, startsAt)).willReturn(CurrentSubscriptionState.RECOVERY_PENDING);
        assertThat(service.canUseProResource(userId, PlanResourceType.PROJECT, resourceId)).isFalse();
        assertThatThrownBy(() -> service.admit(userId, PlanOperationType.GENERATION, UUID.randomUUID(),
                PlanResourceType.PROJECT, resourceId, false))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode())
                .isEqualTo(ErrorCode.PLAN_ACCESS_PENDING);
        assertThat(operations.count()).isZero();
    }

    @Test
    void activeAdminUsesEveryPlanPathWithoutSubscriptionGrantOrBetaUsage() {
        makeAdmin();
        LocalDateTime now = LocalDateTime.ofInstant(NOW, ZoneOffset.ofHours(9));
        given(subscriptionStateService.state(userId, now)).willReturn(CurrentSubscriptionState.RECOVERY_PENDING);
        UUID projectId = UUID.randomUUID();
        UUID operationId = UUID.randomUUID();

        service.admit(userId, PlanOperationType.GENERATION, operationId,
                PlanResourceType.PROJECT, projectId, false);
        service.requireAdmitted(userId, operationId);
        service.complete(userId, operationId);
        service.recordArtifactUse(userId, PlanResourceType.PROJECT, projectId,
                PlanOperationType.PDF_DOWNLOAD, "admin-artifact");
        service.recordArtifactUse(userId, PlanResourceType.PROJECT, projectId,
                PlanOperationType.PDF_DOWNLOAD, "admin-artifact");
        service.inheritProAccess(userId, PlanResourceType.PROJECT, projectId,
                PlanResourceType.PROJECT, UUID.randomUUID());

        assertThat(service.canUseProResource(userId, PlanResourceType.PROJECT, projectId)).isTrue();
        assertThat(operations.findByOperationId(operationId).orElseThrow())
                .extracting(PlanOperation::getStatus, PlanOperation::getAccessBasis, PlanOperation::getSubscriptionId)
                .containsExactly(PlanOperationStatus.SUCCEEDED, PlanAccessBasis.ADMIN, null);
        assertThat(operations.findByUserIdAndIdempotencyKey(userId, "admin-artifact").orElseThrow())
                .extracting(PlanOperation::getAccessBasis, PlanOperation::getSubscriptionId)
                .containsExactly(PlanAccessBasis.ADMIN, null);
        assertThat(grants.count()).isZero();
        assertThat(service.trial(userId)).isEqualTo(new BetaTrial(2, 0, 0, 2));

        jdbc.update("UPDATE users SET status = 'BANNED' WHERE id = ?", userId);
        assertThat(service.canUseProResource(userId, PlanResourceType.PROJECT, projectId)).isFalse();
    }

    @Test
    void adminRevocationBlocksNewFreeUseButPreservesOperationLifecycleAndIdempotency() {
        makeAdmin();
        UUID resourceId = UUID.randomUUID();
        UUID operationId = UUID.randomUUID();
        service.admit(userId, PlanOperationType.GENERATION, operationId,
                PlanResourceType.PROJECT, resourceId, false);
        service.recordArtifactUse(userId, PlanResourceType.PROJECT, resourceId,
                PlanOperationType.PROMPT_COPY, "admin-retry");
        revokeAdmin();

        assertThatThrownBy(() -> service.recordArtifactUse(userId, PlanResourceType.PROJECT, resourceId,
                PlanOperationType.PROMPT_COPY, "admin-retry"))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode())
                .isEqualTo(ErrorCode.PLAN_OPERATION_CONFLICT);
        service.complete(userId, operationId);

        assertThat(operations.findByOperationId(operationId).orElseThrow().getStatus())
                .isEqualTo(PlanOperationStatus.SUCCEEDED);
        assertThat(service.canUseProResource(userId, PlanResourceType.PROJECT, resourceId)).isFalse();
        assertThatThrownBy(() -> service.admit(userId, PlanOperationType.GENERATION, UUID.randomUUID(),
                PlanResourceType.PROJECT, UUID.randomUUID(), false))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode())
                .isEqualTo(ErrorCode.PRO_SUBSCRIPTION_REQUIRED);
        assertThatThrownBy(() -> service.recordArtifactUse(userId, PlanResourceType.PROJECT, resourceId,
                PlanOperationType.PROMPT_COPY, "new-admin-action"))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode())
                .isEqualTo(ErrorCode.PRO_SUBSCRIPTION_REQUIRED);
    }

    private void makeAdmin() {
        jdbc.update("INSERT INTO user_roles(user_id, role) VALUES (?, 'ADMIN')", userId);
    }

    private ProGiftGrant gift(LocalDateTime startsAt, LocalDateTime endsAt) {
        return gifts.saveAndFlush(ProGiftGrant.builder().id(UUID.randomUUID()).userId(userId)
                .grantedBy(userId).startsAt(startsAt).endsAt(endsAt).createdAt(NOW_SEOUL).build());
    }

    private void revokeAdmin() {
        jdbc.update("DELETE FROM user_roles WHERE user_id = ? AND role = 'ADMIN'", userId);
    }
}
