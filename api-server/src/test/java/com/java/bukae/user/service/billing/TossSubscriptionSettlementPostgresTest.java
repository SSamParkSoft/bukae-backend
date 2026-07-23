package com.java.bukae.user.service.billing;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.config.JpaConfig;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.billing.BillingCheckoutSession;
import com.java.bukae.user.entity.billing.BillingCheckoutStatus;
import com.java.bukae.user.entity.billing.BillingFlow;
import com.java.bukae.user.entity.billing.BillingProductCode;
import com.java.bukae.user.entity.billing.PaymentTransactionStatus;
import com.java.bukae.user.entity.credit.CreditBucketType;
import com.java.bukae.user.entity.credit.CreditEventType;
import com.java.bukae.user.entity.subscription.SubscriptionPeriodStatus;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.billing.BillingCheckoutSessionRepository;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.repository.credit.CreditBucketRepository;
import com.java.bukae.user.repository.credit.CreditEventRepository;
import com.java.bukae.user.repository.subscription.SubscriptionPeriodRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.credit.BetaCreditGrantService;
import com.java.bukae.user.service.credit.CreditGrantService;
import com.java.bukae.user.service.credit.CreditLedgerService;
import com.java.bukae.user.service.credit.CreditReservationService;
import com.java.bukae.user.service.subscription.SubscriptionPeriodUsageFence;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("postgres")
@DataJpaTest
@ActiveProfiles("test")
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaConfig.class, ApplicationClockConfig.class, CreditPolicyCatalogV1.class,
        BetaCreditGrantService.class, CreditGrantService.class, CreditReservationService.class,
        CreditLedgerService.class, AccountLifecycleFence.class,
        SubscriptionPeriodUsageFence.class,
        TossSubscriptionSettlementTransactionService.class})
class TossSubscriptionSettlementPostgresTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    private static final Instant APPROVED_AT = Instant.parse("2026-07-23T00:00:00Z");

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

    @Autowired UserRepository userRepository;
    @Autowired BetaCreditGrantService betaCreditGrantService;
    @Autowired BillingCheckoutSessionRepository checkoutSessionRepository;
    @Autowired TossSubscriptionSettlementTransactionService settlementService;
    @Autowired PaymentTransactionRepository transactionRepository;
    @Autowired SubscriptionRepository subscriptionRepository;
    @Autowired SubscriptionPeriodRepository periodRepository;
    @Autowired CreditBucketRepository bucketRepository;
    @Autowired CreditEventRepository eventRepository;

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void monthlyAndSixMonthSettlementIsAtomicAndRetryIsIdempotent() {
        for (BillingProductCode product : List.of(BillingProductCode.PRO_MONTHLY, BillingProductCode.PRO_SIX_MONTH)) {
            UUID userId = createUser(product.name());
            betaCreditGrantService.ensureGranted(userId);
            UUID sessionId = createSession(userId, product);
            ApprovedPayment approved = approved(product, sessionId);

            var first = settlementService.settle(userId, sessionId, approved);
            var second = settlementService.settle(userId, sessionId, approved);

            assertThat(first.status()).isEqualTo(TossSubscriptionSettlementTransactionService.SettlementStatus.PAID);
            assertThat(first.grantedCredits()).isEqualTo(7_000L);
            assertThat(second.status()).isEqualTo(TossSubscriptionSettlementTransactionService.SettlementStatus.PAID);
            assertThat(second.grantedCredits()).isEqualTo(7_000L);
            assertThat(transactionRepository.findByProviderOrderId(approved.orderId())).isPresent()
                    .get().extracting(tx -> tx.getStatus()).isEqualTo(PaymentTransactionStatus.PAID);
            assertThat(subscriptionRepository.findById(first.subscriptionId())).isPresent()
                    .get().extracting(subscription -> subscription.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
            assertThat(periodRepository.findBySubscriptionIdOrderByPeriodIndex(first.subscriptionId()))
                    .hasSize(product == BillingProductCode.PRO_MONTHLY ? 1 : 6)
                    .first().extracting(period -> period.getStatus()).isEqualTo(SubscriptionPeriodStatus.GRANTED);
            assertThat(periodRepository.findBySubscriptionIdOrderByPeriodIndex(first.subscriptionId()).stream()
                    .skip(1)).allSatisfy(period -> assertThat(period.getStatus())
                    .isEqualTo(SubscriptionPeriodStatus.SCHEDULED));
            assertThat(bucketRepository.findByUserId(userId).stream()
                    .filter(bucket -> bucket.getBucketType() == CreditBucketType.PRO_PLAN)).hasSize(1);
            assertThat(eventRepository.countByUserIdAndEventType(userId, CreditEventType.GRANT)).isEqualTo(2);
            assertThat(subscriptionRepository.count()).isEqualTo(product == BillingProductCode.PRO_MONTHLY ? 1 : 2);
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void approvalMismatchCommitsReviewWithoutEntitlements() {
        UUID userId = createUser("mismatch");
        UUID sessionId = createSession(userId, BillingProductCode.PRO_MONTHLY);

        var result = settlementService.settle(userId, sessionId,
                new ApprovedPayment("", "wrong-order", 1L, "USD", null, APPROVED_AT));

        assertThat(result.status()).isEqualTo(TossSubscriptionSettlementTransactionService.SettlementStatus.REVIEW_REQUIRED);
        assertThat(checkoutSessionRepository.findById(sessionId)).isPresent()
                .get().extracting(session -> session.getStatus()).isEqualTo(BillingCheckoutStatus.REVIEW_REQUIRED);
        assertThat(transactionRepository.findByProviderOrderId("order-" + sessionId)).isPresent()
                .get().extracting(transaction -> transaction.getStatus()).isEqualTo(PaymentTransactionStatus.REVIEW_REQUIRED);
        assertThat(subscriptionRepository.existsByUserIdAndStatusIn(
                userId, java.util.EnumSet.allOf(SubscriptionStatus.class))).isFalse();
        assertThat(bucketRepository.findByUserId(userId)).isEmpty();
    }

    private UUID createUser(String suffix) {
        User user = userRepository.save(User.builder()
                .email("toss-settlement-" + suffix + "-" + UUID.randomUUID() + "@example.test")
                .name("Settlement Test")
                .provider("google")
                .providerId("provider-" + UUID.randomUUID())
                .build());
        userRepository.flush();
        return user.getId();
    }

    private UUID createSession(UUID userId, BillingProductCode product) {
        long amount = product == BillingProductCode.PRO_MONTHLY ? 13_800L : 41_400L;
        UUID sessionId = UUID.randomUUID();
        checkoutSessionRepository.saveAndFlush(BillingCheckoutSession.builder()
                .checkoutSessionId(sessionId).userId(userId).productCode(product).flow(BillingFlow.BILLING_AUTH)
                .provider("TOSS").customerKey("customer-" + userId).providerOrderId("order-" + sessionId)
                .amountKrw(amount).currency("KRW").idempotencyKey("idempotency-" + sessionId)
                .status(BillingCheckoutStatus.CONFIRMING)
                .expiresAt(LocalDateTime.ofInstant(APPROVED_AT.plusSeconds(1800), ApplicationClockConfig.SEOUL_ZONE))
                .build());
        return sessionId;
    }

    private ApprovedPayment approved(BillingProductCode product, UUID sessionId) {
        long amount = product == BillingProductCode.PRO_MONTHLY ? 13_800L : 41_400L;
        return new ApprovedPayment("payment-" + sessionId, "order-" + sessionId, amount, "KRW",
                "https://receipt.toss.test/" + sessionId, APPROVED_AT);
    }
}
