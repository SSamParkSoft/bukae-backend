package com.java.bukae.user.credit;

import com.java.bukae.config.JpaConfig;
import com.java.bukae.user.entity.credit.CreditBucket;
import com.java.bukae.user.entity.credit.CreditBucketType;
import com.java.bukae.user.entity.credit.CreditEvent;
import com.java.bukae.user.entity.credit.CreditEventType;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.credit.CreditAllocationRepository;
import com.java.bukae.user.repository.credit.CreditBucketRepository;
import com.java.bukae.user.repository.credit.CreditEventRepository;
import com.java.bukae.user.repository.credit.CreditHistoryRepository;
import com.java.bukae.user.repository.credit.UserCreditRepository;
import com.java.bukae.user.service.billing.CreditPolicyCatalogV1;
import com.java.bukae.user.service.credit.BetaCreditGrantService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.MountableFile;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("postgres")
@DataJpaTest
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaConfig.class, CreditPolicyCatalogV1.class, BetaCreditGrantService.class})
class CreditPolicyPersistencePostgresTest {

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
    private BetaCreditGrantService betaCreditGrantService;
    @Autowired
    private UserCreditRepository userCreditRepository;
    @Autowired
    private CreditBucketRepository creditBucketRepository;
    @Autowired
    private CreditEventRepository creditEventRepository;
    @Autowired
    private CreditAllocationRepository creditAllocationRepository;
    @Autowired
    private CreditHistoryRepository creditHistoryRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void creditBucket_shouldEnforceUniqueGrantKey() {
        String grantKey = "beta:v1:" + UUID.randomUUID();
        UUID userId = createUser();
        creditBucketRepository.saveAndFlush(betaBucket(userId, grantKey));

        assertThatThrownBy(() -> creditBucketRepository.saveAndFlush(betaBucket(userId, grantKey)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void creditEvent_shouldEnforceUniqueIdempotencyKey() {
        UUID userId = createUser();
        String idempotencyKey = "beta:v1:" + userId;
        creditEventRepository.saveAndFlush(grantEvent(userId, idempotencyKey));

        assertThatThrownBy(() -> creditEventRepository.saveAndFlush(grantEvent(userId, idempotencyKey)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void userCredit_shouldSupportPessimisticLookup() {
        UUID userId = createUser();
        betaCreditGrantService.ensureGranted(userId);

        assertThat(userCreditRepository.findByIdForUpdate(userId)).isPresent();
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void betaGrant_shouldRemainSingleUnderConcurrentFirstAccess() throws Exception {
        UUID userId = createUser();
        int concurrency = 8;
        CountDownLatch ready = new CountDownLatch(concurrency);
        CountDownLatch start = new CountDownLatch(1);

        try (ExecutorService executor = Executors.newFixedThreadPool(concurrency)) {
            List<Future<Long>> futures = new ArrayList<>();
            for (int i = 0; i < concurrency; i++) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    return betaCreditGrantService.ensureGranted(userId).getBalance();
                }));
            }

            ready.await();
            start.countDown();

            for (Future<Long> future : futures) {
                assertThat(future.get()).isEqualTo(3_000L);
            }
        }

        assertThat(userCreditRepository.findById(userId).orElseThrow().getBalance()).isEqualTo(3_000L);
        assertThat(creditBucketRepository.countByUserId(userId)).isEqualTo(1L);
        assertThat(creditEventRepository.countByUserIdAndEventType(userId, CreditEventType.GRANT)).isEqualTo(1L);
        assertThat(creditAllocationRepository.countByUserId(userId)).isEqualTo(1L);
        assertThat(creditHistoryRepository.countByUserId(userId)).isEqualTo(1L);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void manualSchemaDdl_shouldApplyAgainstActualHibernateTableNames() throws Exception {
        jdbcTemplate.execute("DROP TABLE IF EXISTS credit_allocations, credit_events, credit_buckets CASCADE");

        Path ddlPath = Path.of(
                System.getProperty("user.dir"),
                "..",
                "ops",
                "database",
                "2026-07-13-credit-policy-v1-schema.sql").normalize();
        org.testcontainers.containers.Container.ExecResult result = executePsql(
                ddlPath,
                "/tmp/credit-policy-v1-schema.sql");

        assertThat(result.getExitCode())
                .withFailMessage(result.getStderr())
                .isZero();
        assertThat(jdbcTemplate.queryForObject(
                """
                        SELECT count(*)
                        FROM information_schema.tables
                        WHERE table_schema = 'public'
                          AND table_name IN ('credit_buckets', 'credit_events', 'credit_allocations')
                        """,
                Integer.class)).isEqualTo(3);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void resetSql_shouldRequireExplicitDevTestConfirmation() throws Exception {
        UUID userId = createUser();
        betaCreditGrantService.ensureGranted(userId);
        Path resetPath = Path.of(
                System.getProperty("user.dir"),
                "..",
                "ops",
                "database",
                "2026-07-13-dev-test-credit-reset.sql").normalize();

        org.testcontainers.containers.Container.ExecResult rejected = executePsql(
                resetPath,
                "/tmp/dev-test-credit-reset.sql",
                "--set", "credit_reset_confirmation=WRONG",
                "--set", "target_environment=development");

        assertThat(rejected.getExitCode()).isEqualTo(3);
        assertThat(userCreditRepository.findById(userId)).isPresent();

        org.testcontainers.containers.Container.ExecResult accepted = executePsql(
                resetPath,
                "/tmp/dev-test-credit-reset.sql",
                "--set", "credit_reset_confirmation=RESET_DEV_TEST_CREDITS",
                "--set", "target_environment=test");

        assertThat(accepted.getExitCode())
                .withFailMessage(accepted.getStderr())
                .isZero();
        assertThat(userCreditRepository.findById(userId)).isEmpty();
        assertThat(creditBucketRepository.countByUserId(userId)).isZero();
        assertThat(creditEventRepository.countByUserIdAndEventType(userId, CreditEventType.GRANT)).isZero();
    }

    private CreditBucket betaBucket(UUID userId, String grantKey) {
        return CreditBucket.builder()
                .bucketId(UUID.randomUUID())
                .userId(userId)
                .bucketType(CreditBucketType.BETA)
                .grantKey(grantKey)
                .originalAmount(3_000L)
                .remainingAmount(3_000L)
                .grantedAt(LocalDateTime.now())
                .build();
    }

    private CreditEvent grantEvent(UUID userId, String idempotencyKey) {
        return CreditEvent.builder()
                .eventId(UUID.randomUUID())
                .userId(userId)
                .eventType(CreditEventType.GRANT)
                .amount(3_000L)
                .balanceSnapshot(3_000L)
                .idempotencyKey(idempotencyKey)
                .description("Beta v1 최초 지급")
                .build();
    }

    private UUID createUser() {
        String suffix = UUID.randomUUID().toString();
        return userRepository.saveAndFlush(User.builder()
                        .email("credit-" + suffix + "@test.local")
                        .name("Credit Test")
                        .provider("test")
                        .providerId(suffix)
                        .build())
                .getId();
    }

    private org.testcontainers.containers.Container.ExecResult executePsql(
            Path hostPath,
            String containerPath,
            String... extraArguments) throws Exception {
        POSTGRES.copyFileToContainer(MountableFile.forHostPath(hostPath), containerPath);
        List<String> command = new ArrayList<>(List.of(
                "env",
                "PGPASSWORD=" + POSTGRES.getPassword(),
                "psql",
                "-U", POSTGRES.getUsername(),
                "-d", POSTGRES.getDatabaseName(),
                "--set", "ON_ERROR_STOP=1"));
        command.addAll(List.of(extraArguments));
        command.addAll(List.of("--file", containerPath));
        return POSTGRES.execInContainer(command.toArray(String[]::new));
    }
}
