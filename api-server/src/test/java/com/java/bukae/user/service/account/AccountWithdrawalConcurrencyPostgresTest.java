package com.java.bukae.user.service.account;

import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectWorkflowOutbox;
import com.java.bukae.project.entity.ProjectWorkflowOutboxSignalType;
import com.java.bukae.project.entity.ProjectWorkflowOutboxStatus;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ProjectWorkflowOutboxRepository;
import com.java.bukae.config.JpaConfig;
import com.java.bukae.user.dto.account.WithdrawalCheckResponse;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.entity.credit.CreditEvent;
import com.java.bukae.user.entity.credit.CreditEventStatus;
import com.java.bukae.user.entity.credit.CreditEventType;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.credit.CreditEventRepository;
import jakarta.persistence.EntityManager;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("postgres")
@DataJpaTest
@ActiveProfiles("test")
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaConfig.class, AccountLifecycleFence.class, AccountWithdrawalService.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Timeout(value = 20, unit = TimeUnit.SECONDS)
class AccountWithdrawalConcurrencyPostgresTest {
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

    @Autowired private UserRepository userRepository;
    @Autowired private ProjectRepository projectRepository;
    @Autowired private ProjectWorkflowOutboxRepository outboxRepository;
    @Autowired private AccountLifecycleFence lifecycleFence;
    @Autowired private AccountWithdrawalService withdrawalService;
    @Autowired private CreditEventRepository creditEventRepository;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private EntityManager entityManager;
    @Autowired private JdbcTemplate jdbcTemplate;

    private TransactionTemplate transactionTemplate;

    @BeforeEach
    void setUp() {
        transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Test
    // Task 5 repository-path contract: the production creator service is covered by the
    // six focused ordering tests; this fixture exercises the real outbox mutation/predicate.
    void creatorFirst_realOutboxRepositoryPath_blocksWithdrawalAfterFenceCommit() throws Exception {
        Fixture fixture = seedUserWithPendingOutbox();
        CountDownLatch creatorLocked = new CountDownLatch(1);
        CountDownLatch withdrawalStarted = new CountDownLatch(1);
        CountDownLatch releaseCreator = new CountDownLatch(1);

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<Void> creator = executor.submit(() -> {
                transactionTemplate.executeWithoutResult(status -> {
                    lifecycleFence.lockActive(fixture.userId());
                    ProjectWorkflowOutbox outbox = outboxRepository.findById(fixture.outboxId()).orElseThrow();
                    outbox.markDispatching();
                    outboxRepository.saveAndFlush(outbox);
                    creatorLocked.countDown();
                    await(withdrawalStarted);
                    await(releaseCreator);
                });
                return null;
            });
            Future<WithdrawalCheckResponse> withdrawal = null;
            try {
                await(creatorLocked);
                withdrawal = executor.submit(() -> {
                    withdrawalStarted.countDown();
                    return withdrawalService.withdraw(fixture.userId());
                });
                await(withdrawalStarted);
                assertThat(awaitAdvisoryWaiter()).isTrue();
            } finally {
                releaseCreator.countDown();
            }

            creator.get(10, TimeUnit.SECONDS);
            assertThat(withdrawal).isNotNull();
            WithdrawalCheckResponse result = withdrawal.get(10, TimeUnit.SECONDS);
            assertThat(result.allowed()).isFalse();
            assertThat(result.blockers()).extracting("code")
                    .contains("PROJECT_IN_PROGRESS");
            assertThat(outboxStatus(fixture.outboxId())).isEqualTo(ProjectWorkflowOutboxStatus.DISPATCHING);
            Boolean outboxBlocked = transactionTemplate.execute(status ->
                    outboxRepository.existsDispatchingByUserId(fixture.userId()));
            assertThat(outboxBlocked).isTrue();
        }
    }

    @Test
    // Task 5 boundary only: AccountWithdrawalService.withdraw does not mutate User yet.
    void withdrawalFirst_fenceAndUserTransition_then_realLockActiveCreatorFailsClosed_task5Boundary() throws Exception {
        UUID userId = seedActiveUser();
        CountDownLatch withdrawalCommitted = new CountDownLatch(1);

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<Void> withdrawalBoundary = executor.submit(() -> {
                transactionTemplate.executeWithoutResult(status -> {
                    lifecycleFence.lock(userId);
                    User user = userRepository.findByIdForUpdate(userId).orElseThrow();
                    user.withdraw(Instant.now());
                    userRepository.saveAndFlush(user);
                    withdrawalCommitted.countDown();
                });
                return null;
            });
            Future<Boolean> blockerCreator = executor.submit(() -> {
                await(withdrawalCommitted);
                try {
                    transactionTemplate.executeWithoutResult(status -> lifecycleFence.lockActive(userId));
                    return true;
                } catch (RuntimeException expected) {
                    return false;
                }
            });

            withdrawalBoundary.get(10, TimeUnit.SECONDS);
            assertThat(blockerCreator.get(10, TimeUnit.SECONDS)).isFalse();
        }

        User withdrawn = userRepository.findById(userId).orElseThrow();
        assertThat(withdrawn.getStatus()).isEqualTo(UserStatus.WITHDRAWN);
        assertThat(projectRepository.existsByUserIdAndStatusNotIn(
                userId, java.util.List.of(com.java.bukae.project.entity.ProjectStatus.COMPLETED,
                        com.java.bukae.project.entity.ProjectStatus.FAILED,
                com.java.bukae.project.entity.ProjectStatus.CANCELLED))).isFalse();
    }

    @Test
    void creditPredicate_requiresReservationTypeAndReservedOrPartiallySettledStatus() {
        UUID reservedUser = seedActiveUser();
        UUID partialUser = seedActiveUser();
        UUID settledUser = seedActiveUser();
        UUID refundUser = seedActiveUser();
        insertCreditEvent(reservedUser, CreditEventType.RESERVATION, CreditEventStatus.RESERVED);
        insertCreditEvent(partialUser, CreditEventType.RESERVATION, CreditEventStatus.PARTIALLY_SETTLED);
        insertCreditEvent(settledUser, CreditEventType.RESERVATION, CreditEventStatus.SETTLED);
        insertCreditEvent(refundUser, CreditEventType.SUBSCRIPTION_REFUND, CreditEventStatus.RESERVED);

        assertThat(creditPredicate(reservedUser)).isTrue();
        assertThat(creditPredicate(partialUser)).isTrue();
        assertThat(creditPredicate(settledUser)).isFalse();
        assertThat(creditPredicate(refundUser)).isFalse();
    }

    private Fixture seedUserWithPendingOutbox() {
        return transactionTemplate.execute(status -> {
            User user = userRepository.save(User.builder()
                    .email("withdrawal-" + UUID.randomUUID() + "@test.local")
                    .name("Withdrawal Test")
                    .provider("google")
                    .providerId(UUID.randomUUID().toString())
                    .build());
            Project project = Project.create(user.getId(), "Withdrawal project");
            project.updateStatus(com.java.bukae.project.entity.ProjectStatus.COMPLETED,
                    com.java.bukae.project.entity.ProjectCurrentStep.RESULT);
            projectRepository.save(project);
            ProjectWorkflowOutbox outbox = outboxRepository.save(ProjectWorkflowOutbox.pending(
                    project.getProjectId(), ProjectWorkflowOutboxSignalType.START_PROJECT,
                    "withdrawal-test:" + project.getProjectId(), Map.of("projectId", project.getProjectId().toString())));
            outboxRepository.flush();
            return new Fixture(user.getId(), outbox.getOutboxId());
        });
    }

    private UUID seedActiveUser() {
        return transactionTemplate.execute(status -> userRepository.save(User.builder()
                .email("withdrawal-" + UUID.randomUUID() + "@test.local")
                .name("Withdrawal Test")
                .provider("google")
                .providerId(UUID.randomUUID().toString())
                .build()).getId());
    }

    private ProjectWorkflowOutboxStatus outboxStatus(UUID outboxId) {
        return transactionTemplate.execute(status -> entityManager.find(ProjectWorkflowOutbox.class, outboxId).getStatus());
    }

    private void insertCreditEvent(UUID userId, CreditEventType type, CreditEventStatus status) {
        transactionTemplate.executeWithoutResult(transaction -> creditEventRepository.saveAndFlush(CreditEvent.builder()
                .eventId(UUID.randomUUID())
                .userId(userId)
                .eventType(type)
                .status(status)
                .requestedAmount(100L)
                .committedAmount(0L)
                .releasedAmount(0L)
                .balanceSnapshot(100L)
                .idempotencyKey("withdrawal-credit:" + UUID.randomUUID())
                .description("withdrawal predicate fixture")
                .build()));
    }

    private boolean creditPredicate(UUID userId) {
        return transactionTemplate.execute(status -> creditEventRepository.existsReservationInProgressByUserId(userId));
    }

    private boolean awaitAdvisoryWaiter() throws InterruptedException {
        long deadline = System.nanoTime() + 2_000_000_000L;
        while (System.nanoTime() < deadline) {
            Integer waiting = jdbcTemplate.queryForObject(
                    "SELECT count(*) FROM pg_locks WHERE locktype = 'advisory' AND NOT granted", Integer.class);
            if (waiting != null && waiting > 0) {
                return true;
            }
            Thread.sleep(10L);
        }
        return false;
    }

    private void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(5, TimeUnit.SECONDS))
                    .as("latch did not complete within 5 seconds")
                    .isTrue();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }

    private record Fixture(UUID userId, UUID outboxId) {
    }
}
