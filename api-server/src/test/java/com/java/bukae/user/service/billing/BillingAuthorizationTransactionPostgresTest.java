package com.java.bukae.user.service.billing;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.config.JpaConfig;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.billing.BillingCheckoutSession;
import com.java.bukae.user.entity.billing.BillingCheckoutStatus;
import com.java.bukae.user.entity.billing.BillingFlow;
import com.java.bukae.user.entity.billing.BillingPaymentMethod;
import com.java.bukae.user.entity.billing.BillingProductCode;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.billing.BillingCheckoutSessionRepository;
import com.java.bukae.user.repository.billing.BillingPaymentMethodRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.payment.BillingKeyCipher;
import org.junit.jupiter.api.BeforeEach;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

@Tag("postgres")
@DataJpaTest
@ActiveProfiles("test")
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaConfig.class, ApplicationClockConfig.class, AccountLifecycleFence.class})
class BillingAuthorizationTransactionPostgresTest {
    private static final Instant NOW = Instant.parse("2026-07-24T00:00:00Z");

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

    @MockitoBean
    BillingKeyCipher billingKeyCipher;

    @Autowired UserRepository userRepository;
    @Autowired BillingCheckoutSessionRepository sessionRepository;
    @Autowired BillingPaymentMethodRepository paymentMethodRepository;
    @Autowired AccountLifecycleFence lifecycleFence;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired JdbcTemplate jdbcTemplate;

    @BeforeEach
    void createProductionPartialUniqueIndex() {
        jdbcTemplate.execute("CREATE UNIQUE INDEX IF NOT EXISTS ux_billing_payment_methods_active_user_provider "
                + "ON billing_payment_methods (user_id, provider) WHERE active");
    }

    @Test
    void replacementFinalizeDisablesExistingActiveBeforeInsertingNewActive() {
        User user = userRepository.saveAndFlush(User.builder()
                .email("billing-auth-" + UUID.randomUUID() + "@example.test")
                .name("Billing Auth Test")
                .provider("google")
                .providerId(UUID.randomUUID().toString())
                .build());
        UUID oldMethodId = UUID.randomUUID();
        paymentMethodRepository.saveAndFlush(BillingPaymentMethod.builder()
                .paymentMethodId(oldMethodId).userId(user.getId()).provider("TOSS")
                .customerKey("bukae_c_old").billingKeyCiphertext("v1:old")
                .encryptionKeyVersion(1).status("ACTIVE").active(true)
                .registeredAt(LocalDateTime.now()).build());
        UUID sessionId = UUID.randomUUID();
        sessionRepository.saveAndFlush(BillingCheckoutSession.builder()
                .checkoutSessionId(sessionId).userId(user.getId()).productCode(BillingProductCode.PRO_MONTHLY)
                .flow(BillingFlow.BILLING_AUTH).provider("TOSS").customerKey("bukae_c_new")
                .providerOrderId("order-" + sessionId).amountKrw(13_800L).currency("KRW")
                .idempotencyKey("idempotency-" + sessionId).status(BillingCheckoutStatus.CONFIRMING)
                .expiresAt(LocalDateTime.ofInstant(NOW.plusSeconds(1_800), ApplicationClockConfig.SEOUL_ZONE)).build());
        given(billingKeyCipher.encrypt("new-billing-key")).willReturn("v1:new");

        BillingAuthorizationTransactionService service = new BillingAuthorizationTransactionService(
                sessionRepository, paymentMethodRepository, lifecycleFence, billingKeyCipher,
                new com.java.bukae.user.config.TossPaymentsProperties(
                        "client", "secret", java.net.URI.create("https://api.toss.test"),
                        java.net.URI.create("https://bukae.test/billing"),
                        "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=", 1),
                Clock.fixed(NOW, ZoneOffset.UTC));
        new TransactionTemplate(transactionManager).execute(status -> service.finalizeSuccess(
                user.getId(), sessionId, "new-billing-key", "bukae_c_new", "Hyundai", "****1234"));

        List<BillingPaymentMethod> methods = paymentMethodRepository.findAll().stream()
                .filter(method -> user.getId().equals(method.getUserId()) && "TOSS".equals(method.getProvider()))
                .toList();
        assertThat(methods).hasSize(2);
        assertThat(methods).filteredOn(BillingPaymentMethod::isActive).hasSize(1);
        assertThat(methods).filteredOn(method -> oldMethodId.equals(method.getPaymentMethodId()))
                .singleElement().extracting(BillingPaymentMethod::getStatus).isEqualTo("DISABLED");
    }
}
