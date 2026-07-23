package com.java.bukae.user.service.subscription;

import com.java.bukae.config.JpaConfig;
import com.java.bukae.user.entity.billing.BillingRenewalAttempt;
import com.java.bukae.user.entity.billing.BillingRenewalAttemptStatus;
import com.java.bukae.user.repository.billing.BillingRenewalAttemptRepository;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("postgres")
@DataJpaTest
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(JpaConfig.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class SubscriptionRenewalConcurrencyPostgresTest {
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

    @Autowired
    private BillingRenewalAttemptRepository repository;
    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void twoNodes_claimOneAttemptWithSkipLocked() throws Exception {
        LocalDateTime now = LocalDateTime.now().withNano(0);
        BillingRenewalAttempt attempt = new TransactionTemplate(transactionManager).execute(status ->
                repository.saveAndFlush(BillingRenewalAttempt.builder()
                        .renewalAttemptId(UUID.randomUUID()).sourceSubscriptionId(UUID.randomUUID())
                        .paymentMethodId(UUID.randomUUID()).logicalRenewalKey("concurrency-" + UUID.randomUUID())
                        .attemptNumber(0).providerOrderId("renewal-order-" + UUID.randomUUID())
                        .originalDueAt(now.minusMinutes(1)).status(BillingRenewalAttemptStatus.PENDING).build()));

        CountDownLatch firstLocked = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        AtomicReference<List<UUID>> firstClaim = new AtomicReference<>(List.of());
        AtomicReference<List<UUID>> secondClaim = new AtomicReference<>(List.of());

        Thread first = new Thread(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            List<BillingRenewalAttempt> rows = repository.findDueForUpdateSkipLocked(now, 1);
            rows.forEach(BillingRenewalAttempt::markProcessing);
            firstClaim.set(rows.stream().map(BillingRenewalAttempt::getRenewalAttemptId).toList());
            firstLocked.countDown();
            await(releaseFirst);
        }));
        Thread second = new Thread(() -> {
            await(firstLocked);
            secondClaim.set(new TransactionTemplate(transactionManager).execute(status ->
                    repository.findDueForUpdateSkipLocked(now, 1).stream()
                            .map(BillingRenewalAttempt::getRenewalAttemptId).toList()));
        });

        first.start();
        second.start();
        assertThat(firstLocked.await(10, TimeUnit.SECONDS)).isTrue();
        second.join(10_000);
        releaseFirst.countDown();
        first.join(10_000);

        assertThat(firstClaim.get()).containsExactly(attempt.getRenewalAttemptId());
        assertThat(secondClaim.get()).isEmpty();
        assertThat(repository.findById(attempt.getRenewalAttemptId())).get()
                .extracting(BillingRenewalAttempt::getStatus)
                .isEqualTo(BillingRenewalAttemptStatus.PROCESSING);
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) {
                throw new AssertionError("latch timed out");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError("latch interrupted", exception);
        }
    }
}
