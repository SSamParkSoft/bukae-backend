package com.java.bukae.user.service.billing;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.config.JpaConfig;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.billing.*;
import com.java.bukae.user.entity.subscription.ProductCode;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.billing.BillingCheckoutSessionRepository;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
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
@Import({JpaConfig.class, ApplicationClockConfig.class, SubscriptionProductCatalog.class,
        AccountLifecycleFence.class, TossSubscriptionSettlementTransactionService.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class TossSubscriptionSettlementPostgresTest {
    private static final Instant APPROVED_AT = Instant.parse("2026-09-15T03:00:00Z");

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
    @Autowired BillingCheckoutSessionRepository sessions;
    @Autowired PaymentTransactionRepository payments;
    @Autowired SubscriptionRepository subscriptions;
    @Autowired TossSubscriptionSettlementTransactionService service;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean BillingNotificationService billingNotificationService;

    @Test
    void monthlyAndSixMonthSettlementRetryCreatesOnePaymentAndSubscription() {
        for (BillingProductCode product : List.of(BillingProductCode.PRO_MONTHLY,
                BillingProductCode.PRO_SIX_MONTH)) {
            UUID userId = createUser(product.name());
            UUID sessionId = createSession(userId, product);
            ApprovedPayment approved = approved(product, sessionId);

            var first = service.settle(userId, sessionId, approved);
            var second = service.settle(userId, sessionId, approved);

            assertThat(first.status()).isEqualTo(TossSubscriptionSettlementTransactionService.SettlementStatus.PAID);
            assertThat(second.status()).isEqualTo(TossSubscriptionSettlementTransactionService.SettlementStatus.PAID);
            assertThat(second.paymentTransactionId()).isEqualTo(first.paymentTransactionId());
            assertThat(second.subscriptionId()).isEqualTo(first.subscriptionId());
            assertThat(payments.findByProviderOrderId(approved.orderId())).isPresent()
                    .get().extracting(PaymentTransaction::getStatus).isEqualTo(PaymentTransactionStatus.PAID);
            Subscription persisted = subscriptions.findById(first.subscriptionId()).orElseThrow();
            ProductCode expectedProduct = product == BillingProductCode.PRO_MONTHLY
                    ? ProductCode.PRO_MONTHLY : ProductCode.PRO_SIX_MONTH;
            int expectedTerm = product == BillingProductCode.PRO_MONTHLY ? 1 : 6;
            assertThat(persisted.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
            assertThat(persisted.getProductCode()).isEqualTo(expectedProduct);
            assertThat(persisted.getTermMonths()).isEqualTo(expectedTerm);
            assertThat(persisted.getTotalPriceKrw()).isEqualTo(amount(product));
            assertThat(persisted.getServiceEndAt()).isEqualTo(persisted.getServiceStartAt().plusMonths(expectedTerm));
            assertThat(subscriptions.findTopByUserIdOrderByCreatedAtDesc(userId)).isPresent()
                    .get().extracting(Subscription::getSubscriptionId).isEqualTo(first.subscriptionId());
            assertThat(subscriptionCount(userId)).isEqualTo(1L);
            assertThat(paymentCount(userId)).isEqualTo(1L);
        }
    }

    @Test
    void approvalMismatchCommitsReviewWithoutEntitlement() {
        UUID userId = createUser("approval-mismatch");
        UUID sessionId = createSession(userId, BillingProductCode.PRO_MONTHLY);

        var result = service.settle(userId, sessionId,
                new ApprovedPayment("payment-key", "wrong-order", 1L, "USD", null, APPROVED_AT));

        assertThat(result.status()).isEqualTo(TossSubscriptionSettlementTransactionService.SettlementStatus.REVIEW_REQUIRED);
        assertThat(sessions.findById(sessionId)).get().extracting(BillingCheckoutSession::getStatus)
                .isEqualTo(BillingCheckoutStatus.REVIEW_REQUIRED);
        assertThat(payments.findByProviderOrderId("order-" + sessionId)).get()
                .extracting(PaymentTransaction::getStatus).isEqualTo(PaymentTransactionStatus.REVIEW_REQUIRED);
        assertThat(subscriptions.findTopByUserIdOrderByCreatedAtDesc(userId)).isEmpty();
        assertThat(subscriptionCount(userId)).isZero();
        assertThat(paymentCount(userId)).isEqualTo(1L);
    }

    @Test
    void sameUserPaidTransactionMismatchReviewsCheckoutButPreservesPaidEntitlement() {
        UUID userId = createUser("paid-mismatch");
        UUID subscriptionId = UUID.randomUUID();
        LocalDateTime paidAt = LocalDateTime.ofInstant(APPROVED_AT, ApplicationClockConfig.SEOUL_ZONE);
        subscriptions.saveAndFlush(Subscription.builder()
                .subscriptionId(subscriptionId).userId(userId).productCode(ProductCode.PRO_SIX_MONTH)
                .status(SubscriptionStatus.ACTIVE).serviceStartAt(paidAt).serviceEndAt(paidAt.plusMonths(6))
                .totalPriceKrw(59_400L).termMonths(6).policyVersion("unlimited-v1").build());
        UUID sessionId = createSession(userId, BillingProductCode.PRO_MONTHLY);
        PaymentTransaction paid = PaymentTransaction.builder().paymentTransactionId(UUID.randomUUID())
                .userId(userId).productCode(BillingProductCode.PRO_SIX_MONTH)
                .status(PaymentTransactionStatus.CREATED).paymentOrigin(PaymentOrigin.PG)
                .amountKrw(59_400L).currency("KRW").idempotencyKey("order-" + sessionId)
                .providerOrderId("order-" + sessionId).paymentReference("original-payment-key")
                .statusChangedAt(paidAt).build();
        paid.markPaidForSubscription(subscriptionId, paidAt);
        payments.saveAndFlush(paid);

        var result = service.settle(userId, sessionId, approved(BillingProductCode.PRO_MONTHLY, sessionId));

        assertThat(result.status()).isEqualTo(TossSubscriptionSettlementTransactionService.SettlementStatus.REVIEW_REQUIRED);
        assertThat(sessions.findById(sessionId)).get().extracting(BillingCheckoutSession::getStatus)
                .isEqualTo(BillingCheckoutStatus.REVIEW_REQUIRED);
        assertThat(payments.findById(paid.getPaymentTransactionId())).get()
                .extracting(PaymentTransaction::getStatus).isEqualTo(PaymentTransactionStatus.PAID);
        assertThat(subscriptions.findById(subscriptionId)).get().extracting(Subscription::getStatus)
                .isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(subscriptionCount(userId)).isEqualTo(1L);
        assertThat(paymentCount(userId)).isEqualTo(1L);
    }

    private UUID createUser(String suffix) {
        User user = users.saveAndFlush(User.builder()
                .email("settlement-" + suffix + "-" + UUID.randomUUID() + "@example.test")
                .name("Settlement Test").provider("google").providerId(UUID.randomUUID().toString()).build());
        return user.getId();
    }

    private UUID createSession(UUID userId, BillingProductCode product) {
        long amount = amount(product);
        UUID sessionId = UUID.randomUUID();
        sessions.saveAndFlush(BillingCheckoutSession.builder()
                .checkoutSessionId(sessionId).userId(userId).productCode(product).flow(BillingFlow.BILLING_AUTH)
                .provider("TOSS").customerKey("customer-" + userId).providerOrderId("order-" + sessionId)
                .amountKrw(amount).currency("KRW").idempotencyKey("idempotency-" + sessionId)
                .status(BillingCheckoutStatus.CONFIRMING)
                .expiresAt(LocalDateTime.ofInstant(APPROVED_AT.plusSeconds(1800), ApplicationClockConfig.SEOUL_ZONE))
                .build());
        return sessionId;
    }

    private ApprovedPayment approved(BillingProductCode product, UUID sessionId) {
        return new ApprovedPayment("payment-" + sessionId, "order-" + sessionId, amount(product), "KRW",
                "https://receipt.toss.test/" + sessionId, APPROVED_AT);
    }

    private long amount(BillingProductCode product) {
        return product == BillingProductCode.PRO_MONTHLY ? 15_900L : 59_400L;
    }

    private long subscriptionCount(UUID userId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM subscriptions WHERE user_id = ?", Long.class, userId);
    }

    private long paymentCount(UUID userId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM payment_transactions WHERE user_id = ?", Long.class, userId);
    }
}
