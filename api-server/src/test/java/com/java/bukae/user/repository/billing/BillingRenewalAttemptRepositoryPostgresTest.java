package com.java.bukae.user.repository.billing;

import com.java.bukae.config.JpaConfig;
import com.java.bukae.user.entity.billing.BillingRenewalAttempt;
import com.java.bukae.user.entity.billing.BillingRenewalAttemptStatus;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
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
class BillingRenewalAttemptRepositoryPostgresTest {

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
    }

    @Autowired
    private BillingRenewalAttemptRepository repository;

    @Test
    void dueClaim_excludesFutureOriginalDueWhenRetryAtIsNull() {
        LocalDateTime now = LocalDateTime.now().withNano(0);
        BillingRenewalAttempt past = attempt(now.minusMinutes(1), "past");
        BillingRenewalAttempt future = attempt(now.plusDays(1), "future");
        repository.saveAllAndFlush(java.util.List.of(past, future));

        assertThat(repository.findDueForUpdateSkipLocked(now, 10))
                .extracting(BillingRenewalAttempt::getRenewalAttemptId)
                .containsExactly(past.getRenewalAttemptId());
    }

    private BillingRenewalAttempt attempt(LocalDateTime dueAt, String suffix) {
        return BillingRenewalAttempt.builder()
                .renewalAttemptId(UUID.randomUUID())
                .sourceSubscriptionId(UUID.randomUUID())
                .paymentMethodId(UUID.randomUUID())
                .logicalRenewalKey("logical-" + suffix)
                .attemptNumber(0)
                .providerOrderId("order-" + suffix)
                .originalDueAt(dueAt)
                .retryAt(null)
                .status(BillingRenewalAttemptStatus.PENDING)
                .build();
    }
}
