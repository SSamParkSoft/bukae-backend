package com.java.bukae.user.service.subscription;

import com.java.bukae.config.JpaConfig;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.subscription.ProductCode;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("postgres")
@DataJpaTest
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(JpaConfig.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class SubscriptionRenewalFinalizationPostgresTest {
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
    @Autowired PlatformTransactionManager transactionManager;

    @Test
    void finalizationOrderEndsAndFlushesSourceBeforeInsertingActiveReplacement() {
        LocalDateTime dueAt = LocalDateTime.of(2026, 8, 24, 16, 27, 16);
        User user = users.saveAndFlush(User.builder().email("renewal-" + UUID.randomUUID() + "@test.local")
                .name("renewal").provider("test").providerId(UUID.randomUUID().toString()).build());
        UUID sourceId = UUID.randomUUID();
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> subscriptions.saveAndFlush(subscription(
                sourceId, user.getId(), SubscriptionStatus.ACTIVE, dueAt.minusMonths(1), dueAt)));

        UUID replacementId = UUID.randomUUID();
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            Subscription source = subscriptions.findByIdForUpdate(sourceId).orElseThrow();
            source.end(dueAt);
            subscriptions.flush(); // releases uk_subscriptions_user_active before the replacement insert
            subscriptions.saveAndFlush(subscription(replacementId, user.getId(), SubscriptionStatus.ACTIVE,
                    dueAt, dueAt.plusMonths(1)));
        });

        assertThat(subscriptions.findById(sourceId)).get().extracting(Subscription::getStatus)
                .isEqualTo(SubscriptionStatus.ENDED);
        assertThat(subscriptions.findById(replacementId)).get().extracting(Subscription::getStatus)
                .isEqualTo(SubscriptionStatus.ACTIVE);
    }

    private static Subscription subscription(UUID id, UUID userId, SubscriptionStatus status,
                                             LocalDateTime start, LocalDateTime end) {
        return Subscription.builder().subscriptionId(id).userId(userId).productCode(ProductCode.PRO_MONTHLY)
                .status(status).serviceStartAt(start).serviceEndAt(end).totalPriceKrw(13_800L)
                .monthlyCredits(7_000L).termMonths(1).periodCount(1).refundPerPeriodKrw(13_800L)
                .policyVersion("v1").build();
    }
}
