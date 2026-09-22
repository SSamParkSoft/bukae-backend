package com.java.bukae.user.service.subscription;

import com.java.bukae.config.JpaConfig;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.entity.account.Role;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.billing.*;
import com.java.bukae.user.entity.plan.PlanOperationType;
import com.java.bukae.user.entity.plan.PlanResourceType;
import com.java.bukae.user.entity.subscription.ProductCode;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.repository.plan.PlanOperationRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.billing.BillingNotificationService;
import com.java.bukae.user.service.plan.PlanAccessService;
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
import java.time.ZoneOffset;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

@Tag("postgres")
@DataJpaTest
@ActiveProfiles("test")
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaConfig.class, AccountLifecycleFence.class, CurrentSubscriptionStateService.class,
        PlanAccessService.class, SubscriptionRefundTransactionService.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Timeout(value = 20, unit = TimeUnit.SECONDS)
class SubscriptionRefundAccessPostgresTest {
    private static final Instant NOW = Instant.parse("2026-09-15T03:00:00Z");
    private static final LocalDateTime LOCAL_NOW = LocalDateTime.ofInstant(NOW, ZoneOffset.ofHours(9));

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

    @Autowired UserRepository users;
    @Autowired SubscriptionRepository subscriptions;
    @Autowired PaymentTransactionRepository payments;
    @Autowired PlanOperationRepository operations;
    @Autowired PlanAccessService planAccess;
    @Autowired SubscriptionRefundTransactionService refunds;
    @MockitoBean Clock applicationClock;
    @MockitoBean BillingNotificationService billingNotificationService;

    @BeforeEach
    void setUp() {
        given(applicationClock.instant()).willReturn(NOW);
    }

    @Test
    void refundPrepareAndProAdmissionCannotBothCommit() throws Exception {
        Fixture fixture = fixture("admit");
        UUID operationId = UUID.randomUUID();

        RaceResult result = race(fixture, () -> planAccess.admit(fixture.userId(),
                PlanOperationType.GENERATION, operationId,
                PlanResourceType.PROJECT, UUID.randomUUID(), false));

        assertExactlyOneCommitted(fixture, result);
        assertThat(operations.findByOperationId(operationId).isPresent()).isEqualTo(result.access().success());
    }

    @Test
    void refundPrepareAndProArtifactUseCannotBothCommit() throws Exception {
        Fixture fixture = fixture("artifact");
        String key = "artifact-" + UUID.randomUUID();

        RaceResult result = race(fixture, () -> planAccess.recordArtifactUse(fixture.userId(),
                PlanResourceType.REFERENCE_ANALYSIS, UUID.randomUUID(), PlanOperationType.PROMPT_COPY, key));

        assertExactlyOneCommitted(fixture, result);
        assertThat(operations.findByUserIdAndIdempotencyKey(fixture.userId(), key).isPresent())
                .isEqualTo(result.access().success());
    }

    private RaceResult race(Fixture fixture, AccessAction accessAction) throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        var start = new CyclicBarrier(2);
        try {
            var refund = pool.submit(() -> runAfterBarrier(start,
                    () -> refunds.prepare(fixture.userId(), fixture.subscriptionId(), LOCAL_NOW)));
            var access = pool.submit(() -> runAfterBarrier(start, accessAction));
            return new RaceResult(refund.get(), access.get());
        } finally {
            pool.shutdownNow();
        }
    }

    private Attempt runAfterBarrier(CyclicBarrier barrier, ThrowingAction action) throws Exception {
        barrier.await();
        try {
            action.run();
            return new Attempt(true, null);
        } catch (BusinessException failure) {
            return new Attempt(false, failure.getErrorCode());
        }
    }

    private void assertExactlyOneCommitted(Fixture fixture, RaceResult result) {
        assertThat((result.refund().success() ? 1 : 0) + (result.access().success() ? 1 : 0)).isEqualTo(1);
        if (result.refund().success()) {
            assertThat(result.access().error()).isEqualTo(ErrorCode.PLAN_ACCESS_PENDING);
            assertThat(subscriptions.findById(fixture.subscriptionId())).get()
                    .extracting(Subscription::getStatus).isEqualTo(SubscriptionStatus.REFUND_PENDING);
        } else {
            assertThat(result.refund().error()).isEqualTo(ErrorCode.SUBSCRIPTION_REFUND_NOT_ALLOWED);
            assertThat(subscriptions.findById(fixture.subscriptionId())).get()
                    .extracting(Subscription::getStatus).isEqualTo(SubscriptionStatus.ACTIVE);
        }
    }

    private Fixture fixture(String suffix) {
        User user = users.saveAndFlush(User.builder()
                .email("refund-race-" + suffix + "-" + UUID.randomUUID() + "@example.test")
                .name("Refund Race").provider("test").providerId(UUID.randomUUID().toString())
                .roles(Set.of(Role.USER)).betaTrialEligible(true).build());
        UUID subscriptionId = UUID.randomUUID();
        LocalDateTime paidAt = LOCAL_NOW.minusMinutes(1);
        subscriptions.saveAndFlush(Subscription.builder()
                .subscriptionId(subscriptionId).userId(user.getId()).productCode(ProductCode.PRO_MONTHLY)
                .status(SubscriptionStatus.ACTIVE).serviceStartAt(paidAt).serviceEndAt(paidAt.plusMonths(1))
                .totalPriceKrw(15_900L).termMonths(1).policyVersion("unlimited-v1").build());
        payments.saveAndFlush(PaymentTransaction.builder().paymentTransactionId(UUID.randomUUID())
                .userId(user.getId()).productCode(BillingProductCode.PRO_MONTHLY)
                .status(PaymentTransactionStatus.PAID).paymentOrigin(PaymentOrigin.PG)
                .amountKrw(15_900L).currency("KRW").idempotencyKey("payment-" + subscriptionId)
                .providerOrderId("order-" + subscriptionId).paymentReference("key-" + subscriptionId)
                .subscriptionId(subscriptionId).paidAt(paidAt).statusChangedAt(paidAt).build());
        return new Fixture(user.getId(), subscriptionId);
    }

    @FunctionalInterface
    private interface AccessAction extends ThrowingAction { }

    @FunctionalInterface
    private interface ThrowingAction {
        void run() throws Exception;
    }

    private record Fixture(UUID userId, UUID subscriptionId) { }
    private record Attempt(boolean success, ErrorCode error) { }
    private record RaceResult(Attempt refund, Attempt access) { }
}
