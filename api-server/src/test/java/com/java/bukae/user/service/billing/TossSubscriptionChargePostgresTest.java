package com.java.bukae.user.service.billing;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.config.JpaConfig;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.billing.BillingCheckoutSession;
import com.java.bukae.user.entity.billing.BillingCheckoutStatus;
import com.java.bukae.user.entity.billing.BillingFlow;
import com.java.bukae.user.entity.billing.BillingPaymentMethod;
import com.java.bukae.user.entity.billing.BillingProductCode;
import com.java.bukae.user.entity.billing.PaymentTransactionStatus;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.billing.BillingCheckoutSessionRepository;
import com.java.bukae.user.repository.billing.BillingPaymentMethodRepository;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.payment.BillingKeyCipher;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;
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

import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

@Tag("postgres")
@DataJpaTest
@ActiveProfiles("test")
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaConfig.class, ApplicationClockConfig.class, CreditPolicyCatalogV1.class,
        AccountLifecycleFence.class, TossSubscriptionChargeTransactionService.class})
class TossSubscriptionChargePostgresTest {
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

    @MockitoBean BillingKeyCipher billingKeyCipher;
    @Autowired UserRepository userRepository;
    @Autowired BillingCheckoutSessionRepository sessionRepository;
    @Autowired BillingPaymentMethodRepository paymentMethodRepository;
    @Autowired PaymentTransactionRepository transactionRepository;
    @Autowired TossSubscriptionChargeTransactionService chargeService;

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void claimMovesAuthenticatedSessionOnceAndSecondCallbackOnlyReconciles() {
        User user = userRepository.saveAndFlush(User.builder()
                .email("toss-charge-" + UUID.randomUUID() + "@example.test")
                .name("Charge Test").provider("google").providerId(UUID.randomUUID().toString()).build());
        UUID sessionId = UUID.randomUUID();
        String customerKey = "customer-" + user.getId();
        String orderId = "order-" + sessionId;
        sessionRepository.saveAndFlush(BillingCheckoutSession.builder()
                .checkoutSessionId(sessionId).userId(user.getId()).productCode(BillingProductCode.PRO_MONTHLY)
                .flow(BillingFlow.BILLING_AUTH).provider("TOSS").customerKey(customerKey)
                .providerOrderId(orderId).amountKrw(13_800L).currency("KRW")
                .idempotencyKey("idempotency-" + sessionId).status(BillingCheckoutStatus.AUTHENTICATED)
                .expiresAt(LocalDateTime.now().plusMinutes(30)).build());
        paymentMethodRepository.saveAndFlush(BillingPaymentMethod.builder()
                .paymentMethodId(UUID.randomUUID()).userId(user.getId()).checkoutSessionId(sessionId)
                .provider("TOSS").customerKey(customerKey).billingKeyCiphertext("v1:ciphertext")
                .encryptionKeyVersion(1).status("ACTIVE").active(true).registeredAt(LocalDateTime.now()).build());
        given(billingKeyCipher.decrypt("v1:ciphertext")).willReturn("billing-key");

        var first = chargeService.claim(user.getId(), sessionId, customerKey);
        var second = chargeService.claim(user.getId(), sessionId, customerKey);

        assertThat(first.outcome()).isEqualTo(TossSubscriptionChargeTransactionService.ClaimOutcome.CLAIMED);
        assertThat(first.billingKey()).isEqualTo("billing-key");
        assertThat(second.outcome()).isEqualTo(TossSubscriptionChargeTransactionService.ClaimOutcome.RECONCILE);
        assertThat(transactionRepository.findByProviderOrderId(orderId)).isPresent()
                .get().extracting(tx -> tx.getStatus()).isEqualTo(PaymentTransactionStatus.CREATED);
        assertThat(sessionRepository.findById(sessionId)).isPresent()
                .get().extracting(session -> session.getStatus()).isEqualTo(BillingCheckoutStatus.CONFIRMING);
    }
}
