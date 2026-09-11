package com.java.bukae.user.credit;

import com.java.bukae.config.JpaConfig;
import com.java.bukae.user.entity.credit.CreditBucket;
import com.java.bukae.user.entity.credit.CreditAllocation;
import com.java.bukae.user.entity.credit.CreditBucketType;
import com.java.bukae.user.entity.credit.CreditEvent;
import com.java.bukae.user.entity.credit.CreditEventType;
import com.java.bukae.user.entity.credit.CreditEventStatus;
import com.java.bukae.user.entity.credit.UserCredit;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.dto.credit.CreditAccountResponse;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.credit.CreditAllocationRepository;
import com.java.bukae.user.repository.credit.CreditBucketRepository;
import com.java.bukae.user.repository.credit.CreditEventRepository;
import com.java.bukae.user.repository.credit.CreditHistoryRepository;
import com.java.bukae.user.repository.credit.UserCreditRepository;
import com.java.bukae.user.service.billing.CreditPolicyCatalogV1;
import com.java.bukae.user.service.credit.CreditAccountQueryService;
import com.java.bukae.user.service.credit.BetaCreditGrantService;
import com.java.bukae.user.service.credit.CreditLedgerService;
import com.java.bukae.user.service.credit.CreditGrantService;
import com.java.bukae.user.service.credit.CreditReservationService;
import com.java.bukae.user.service.credit.SpendableCreditPoolService;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.config.BillingProperties;
import com.java.bukae.user.repository.billing.BillingRenewalAttemptRepository;
import com.java.bukae.user.repository.subscription.SubscriptionPeriodRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.purchase.TopUpEligibilityService;
import com.java.bukae.exception.BusinessException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import jakarta.persistence.EntityManager;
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
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

@Tag("postgres")
@DataJpaTest
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaConfig.class, CreditPolicyCatalogV1.class, BetaCreditGrantService.class,
        CreditGrantService.class, CreditReservationService.class, CreditLedgerService.class,
        AccountLifecycleFence.class, SpendableCreditPoolService.class})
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
    @Autowired
    private CreditLedgerService creditLedgerService;
    @Autowired
    private SpendableCreditPoolService spendableCreditPoolService;
    @Autowired
    private EntityManager entityManager;

    @Test
    void creditAccount_shouldReadSpendableBucketsWithoutLockAndKeepLockQueryExecutable() {
        UUID userId = createUser();
        betaCreditGrantService.ensureGranted(userId);
        LocalDateTime now = LocalDateTime.now();

        List<CreditBucket> spendable = spendableCreditPoolService.read(userId, now);
        assertThat(spendable).hasSize(1);
        assertThat(spendable.get(0).getUserId()).isEqualTo(userId);
        assertThat(spendable.get(0).getAvailableAmount()).isEqualTo(1_000L);

        SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
        given(subscriptions.findTopByUserIdOrderByCreatedAtDesc(userId)).willReturn(java.util.Optional.empty());
        CreditAccountResponse account = new CreditAccountQueryService(
                userCreditRepository, creditBucketRepository, subscriptions, mock(SubscriptionPeriodRepository.class),
                new CreditPolicyCatalogV1(), new BillingProperties(false, "disabled"),
                mock(TopUpEligibilityService.class), mock(BillingRenewalAttemptRepository.class),
                Clock.systemUTC(), spendableCreditPoolService).getAccount(userId);
        assertThat(account.balance()).isEqualTo(1_000L);
        assertThat(account.bucketTotals().beta().available()).isEqualTo(1_000L);

        assertThat(spendableCreditPoolService.lock(userId, now))
                .singleElement().satisfies(bucket -> assertThat(bucket.getUserId()).isEqualTo(userId));
    }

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
    void reservation_shouldExcludeUnprovenPlanBucketAndUseEligibleBetaThenTopUp() {
        UUID userId = createUser();
        betaCreditGrantService.ensureGranted(userId);
        CreditBucket plan = addBucket(userId, CreditBucketType.PRO_PLAN, 100L, LocalDateTime.now().plusDays(2));
        CreditBucket topUp = addBucket(userId, CreditBucketType.TOP_UP, 100L, null);
        UUID referenceId = UUID.randomUUID();

        CreditEvent reservation = creditLedgerService.reserve(
                userId, 1_100L, "reservation:" + referenceId, referenceId, "FIFO test");

        List<CreditAllocation> allocations = creditAllocationRepository
                .findByCreditEventIdForUpdate(reservation.getEventId());
        assertThat(allocations).hasSize(2);
        assertThat(allocations).extracting(CreditAllocation::getAllocatedAmount)
                .containsExactly(1_000L, 100L);
        assertThat(creditBucketRepository.findById(plan.getBucketId()).orElseThrow().getReservedAmount()).isZero();
        assertThat(creditBucketRepository.findById(topUp.getBucketId()).orElseThrow().getReservedAmount()).isEqualTo(100L);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void existingWalletWithoutBetaBucket_shouldFailClosed() {
        UUID userId = createUser();
        userCreditRepository.insertIfAbsent(userId);

        assertThatThrownBy(() -> betaCreditGrantService.ensureGranted(userId))
                .isInstanceOf(BusinessException.class);
        assertThat(userCreditRepository.findById(userId).orElseThrow().getBalance()).isZero();
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void concurrentCommitAndRelease_shouldChooseOneTerminalSettlement() throws Exception {
        UUID userId = createUser();
        UUID referenceId = UUID.randomUUID();
        creditLedgerService.reserve(userId, 400L, "reservation:" + referenceId, referenceId, "race");
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<?> commit = executor.submit(() -> { start.await(); return creditLedgerService.commit(referenceId); });
            Future<?> release = executor.submit(() -> { start.await(); return creditLedgerService.releaseSystemFailure(referenceId); });
            start.countDown();
            commit.get();
            release.get();
        }
        CreditEvent settled = creditEventRepository.findByReferenceIdAndEventType(referenceId, CreditEventType.RESERVATION).orElseThrow();
        assertThat(settled.getStatus()).isEqualTo(CreditEventStatus.SETTLED);
        assertThat(settled.getCommittedAmount() + settled.getReleasedAmount()).isEqualTo(400L);
        assertThat(settled.getCommittedAmount() == 400L || settled.getReleasedAmount() == 400L).isTrue();
    }

    @Test
    void cancelledReservation_shouldRestoreBalanceAndRejectLateCommit() {
        UUID userId = createUser();
        UUID referenceId = UUID.randomUUID();
        creditLedgerService.reserve(userId, 400L, "reservation:" + referenceId, referenceId, "cancel");

        CreditEvent released = creditLedgerService.releaseSystemFailure(referenceId);
        CreditEvent lateCommit = creditLedgerService.commit(referenceId);

        assertThat(released.getReleasedAmount()).isEqualTo(400L);
        assertThat(lateCommit.getEventId()).isEqualTo(released.getEventId());
        assertThat(lateCommit.getCommittedAmount()).isZero();
        assertThat(userCreditRepository.findById(userId).orElseThrow().getBalance()).isEqualTo(1_000L);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void absentSystemFailureRelease_shouldCommitAsEmptyWithoutCreatingRefundLedgerRows() {
        UUID absentReference = UUID.randomUUID();

        assertThat(creditLedgerService.releaseSystemFailureIfPresent(absentReference)).isEmpty();
        assertThat(creditEventRepository.findEventIdByReference(absentReference, CreditEventType.RESERVATION))
                .isEmpty();
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void insufficientReservation_shouldRollbackBucketWalletAndEvent() {
        UUID userId = createUser();
        betaCreditGrantService.ensureGranted(userId);
        UUID referenceId = UUID.randomUUID();

        assertThatThrownBy(() -> creditLedgerService.reserve(
                userId, 1_001L, "reservation:" + referenceId, referenceId, "insufficient"))
                .isInstanceOf(BusinessException.class);

        assertThat(userCreditRepository.findById(userId).orElseThrow().getBalance()).isEqualTo(1_000L);
        CreditBucket beta = creditBucketRepository.findByGrantKey("beta:v1:" + userId).orElseThrow();
        assertThat(beta.getAvailableAmount()).isEqualTo(1_000L);
        assertThat(beta.getReservedAmount()).isZero();
        assertThat(creditEventRepository.findEventIdByReference(referenceId, CreditEventType.RESERVATION)).isEmpty();
    }

    @Test
    void duplicateReservationKey_shouldReturnSameEventWithoutSecondDebit() {
        UUID userId = createUser();
        UUID referenceId = UUID.randomUUID();
        String key = "reservation:" + referenceId;

        CreditEvent first = creditLedgerService.reserve(userId, 400L, key, referenceId, "same");
        CreditEvent duplicate = creditLedgerService.reserve(userId, 400L, key, referenceId, "same");

        assertThat(duplicate.getEventId()).isEqualTo(first.getEventId());
        assertThat(userCreditRepository.findById(userId).orElseThrow().getBalance()).isEqualTo(600L);
        assertThat(creditEventRepository.countByUserIdAndEventType(userId, CreditEventType.RESERVATION)).isEqualTo(1L);
    }

    @Test
    void duplicateReservationKey_withDifferentPayload_shouldFailClosed() {
        UUID userId = createUser();
        UUID referenceId = UUID.randomUUID();
        String key = "reservation:" + referenceId;
        creditLedgerService.reserve(userId, 400L, key, referenceId, "original");

        assertThatThrownBy(() -> creditLedgerService.reserve(userId, 401L, key, referenceId, "changed"))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode())
                .isEqualTo(com.java.bukae.exception.ErrorCode.CREDIT_IDEMPOTENCY_CONFLICT);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void concurrentDuplicateReservation_shouldRecoverAsOneDatabaseEvent() throws Exception {
        UUID userId = createUser();
        betaCreditGrantService.ensureGranted(userId);
        UUID referenceId = UUID.randomUUID();
        String key = "reservation:" + referenceId;
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<UUID> first = executor.submit(() -> {
                start.await();
                return creditLedgerService.reserve(userId, 400L, key, referenceId, "same").getEventId();
            });
            Future<UUID> second = executor.submit(() -> {
                start.await();
                return creditLedgerService.reserve(userId, 400L, key, referenceId, "same").getEventId();
            });
            start.countDown();
            assertThat(first.get()).isEqualTo(second.get());
        }
        assertThat(creditEventRepository.countByUserIdAndEventType(userId, CreditEventType.RESERVATION)).isEqualTo(1L);
        assertThat(userCreditRepository.findById(userId).orElseThrow().getBalance()).isEqualTo(600L);
    }

    @Test
    void systemRelease_afterBucketExpiry_shouldRestoreSameBucketWithoutExtendingExpiry() {
        UUID userId = createUser();
        betaCreditGrantService.ensureGranted(userId);
        CreditBucket beta = creditBucketRepository.findByGrantKey("beta:v1:" + userId).orElseThrow();
        UUID referenceId = UUID.randomUUID();
        creditLedgerService.reserve(userId, 100L, "reservation:" + referenceId, referenceId, "expiry grace");
        entityManager.flush();
        LocalDateTime expiredAt = LocalDateTime.now().minusHours(1).truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        jdbcTemplate.update("UPDATE credit_buckets SET expires_at = ? WHERE bucket_id = ?", expiredAt, beta.getBucketId());
        entityManager.clear();

        creditLedgerService.releaseSystemFailure(referenceId);

        CreditBucket restored = creditBucketRepository.findById(beta.getBucketId()).orElseThrow();
        assertThat(restored.getAvailableAmount()).isEqualTo(1_000L);
        assertThat(restored.getReservedAmount()).isZero();
        assertThat(restored.getExpiresAt()).isEqualTo(expiredAt);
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
                assertThat(future.get()).isEqualTo(1_000L);
            }
        }

        assertThat(userCreditRepository.findById(userId).orElseThrow().getBalance()).isEqualTo(1_000L);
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
        ensureRefundHoldSchema();
        ensureReferenceRecoverySchema();
        assertThat(jdbcTemplate.queryForObject(
                """
                        SELECT count(*)
                        FROM information_schema.tables
                        WHERE table_schema = 'public'
                          AND table_name IN ('credit_buckets', 'credit_events', 'credit_allocations')
                        """,
                Integer.class)).isEqualTo(3);

        validateManualCreditSchema();
        UUID userId = createUser();
        betaCreditGrantService.ensureGranted(userId);
        assertThat(creditBucketRepository.findByGrantKey("beta:v1:" + userId)).isPresent();
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void phase2aSchema_shouldUpgradeToPhase2bAndValidateWithCrud() throws Exception {
        jdbcTemplate.execute("DROP TABLE IF EXISTS credit_allocations, credit_events, credit_buckets CASCADE");
        Path phase2a = Path.of(System.getProperty("user.dir"), "src", "test", "resources", "db",
                "credit-policy-v1-phase2a.sql");
        assertThat(executePsql(phase2a, "/tmp/credit-policy-v1-phase2a.sql").getExitCode()).isZero();

        UUID legacyUserId = createUser();
        UUID legacyBucketId = UUID.randomUUID();
        UUID legacyEventId = UUID.randomUUID();
        UUID legacyAllocationId = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO user_credits (user_id, balance, version, created_at, updated_at)
                VALUES (?, 600, 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """, legacyUserId);
        jdbcTemplate.update("""
                INSERT INTO credit_buckets (
                    bucket_id, user_id, bucket_type, grant_key, original_amount, remaining_amount,
                    granted_at, expires_at, version, created_at, updated_at)
                VALUES (?, ?, 'BETA', ?, 1000, 600, CURRENT_TIMESTAMP, NULL, 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """, legacyBucketId, legacyUserId, "legacy-beta:" + legacyUserId);
        jdbcTemplate.update("""
                INSERT INTO credit_events (
                    event_id, user_id, event_type, amount, balance_snapshot, idempotency_key,
                    reference_id, description, created_at)
                VALUES (?, ?, 'GRANT', 1000, 600, ?, ?, 'legacy grant', CURRENT_TIMESTAMP)
                """, legacyEventId, legacyUserId, "legacy-grant:" + legacyUserId, legacyEventId);
        jdbcTemplate.update("""
                INSERT INTO credit_allocations (
                    allocation_id, user_id, credit_event_id, credit_bucket_id, amount, created_at)
                VALUES (?, ?, ?, ?, 1000, CURRENT_TIMESTAMP)
                """, legacyAllocationId, legacyUserId, legacyEventId, legacyBucketId);

        Path upgrade = Path.of(System.getProperty("user.dir"), "..", "ops", "database",
                "2026-07-13-credit-policy-v1-phase2b-upgrade.sql").normalize();
        org.testcontainers.containers.Container.ExecResult upgraded = executePsql(
                upgrade, "/tmp/credit-policy-v1-phase2b-upgrade.sql");
        assertThat(upgraded.getExitCode()).withFailMessage(upgraded.getStderr()).isZero();
        ensureRefundHoldSchema();
        ensureReferenceRecoverySchema();

        assertThat(jdbcTemplate.queryForObject(
                "SELECT balance FROM user_credits WHERE user_id = ?", Long.class, legacyUserId)).isEqualTo(600L);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT bucket_id FROM credit_buckets WHERE user_id = ?", UUID.class, legacyUserId))
                .isEqualTo(legacyBucketId);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM credit_buckets WHERE user_id = ?", Long.class, legacyUserId)).isEqualTo(1L);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT granted_amount FROM credit_buckets WHERE bucket_id = ?", Long.class, legacyBucketId)).isEqualTo(1_000L);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT available_amount FROM credit_buckets WHERE bucket_id = ?", Long.class, legacyBucketId)).isEqualTo(600L);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT event_id FROM credit_events WHERE user_id = ?", UUID.class, legacyUserId))
                .isEqualTo(legacyEventId);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM credit_events WHERE user_id = ?", Long.class, legacyUserId)).isEqualTo(1L);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT requested_amount FROM credit_events WHERE event_id = ?", Long.class, legacyEventId)).isEqualTo(1_000L);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT committed_amount FROM credit_events WHERE event_id = ?", Long.class, legacyEventId)).isEqualTo(1_000L);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT allocation_id FROM credit_allocations WHERE user_id = ?", UUID.class, legacyUserId))
                .isEqualTo(legacyAllocationId);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM credit_allocations WHERE user_id = ?", Long.class, legacyUserId)).isEqualTo(1L);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT allocated_amount FROM credit_allocations WHERE allocation_id = ?", Long.class, legacyAllocationId)).isEqualTo(1_000L);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT committed_amount FROM credit_allocations WHERE allocation_id = ?", Long.class, legacyAllocationId)).isEqualTo(1_000L);

        validateManualCreditSchema();
        UUID userId = createUser();
        betaCreditGrantService.ensureGranted(userId);
        assertThat(creditBucketRepository.findByGrantKey("beta:v1:" + userId)).isPresent();
    }

    private void validateManualCreditSchema() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        LocalContainerEntityManagerFactoryBean factory = new LocalContainerEntityManagerFactoryBean();
        factory.setPersistenceUnitName("manual-credit-schema-validation");
        factory.setDataSource(dataSource);
        factory.setPackagesToScan("com.java.bukae.user.entity.credit");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setJpaPropertyMap(Map.of(
                "hibernate.hbm2ddl.auto", "validate",
                "hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect",
                "hibernate.physical_naming_strategy", "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
        factory.afterPropertiesSet();
        assertThat(factory.getObject()).isNotNull();
        factory.destroy();
    }

    private void ensureRefundHoldSchema() {
        jdbcTemplate.execute("ALTER TABLE credit_buckets ADD COLUMN IF NOT EXISTS refund_held_amount bigint NOT NULL DEFAULT 0");
        jdbcTemplate.execute("ALTER TABLE credit_buckets DROP CONSTRAINT IF EXISTS credit_buckets_check, DROP CONSTRAINT IF EXISTS ck_credit_buckets_amounts, DROP CONSTRAINT IF EXISTS ck_credit_buckets_amounts_phase3c");
        jdbcTemplate.execute("ALTER TABLE credit_buckets ADD CONSTRAINT ck_credit_buckets_amounts_phase3c CHECK (granted_amount > 0 AND available_amount >= 0 AND reserved_amount >= 0 AND refund_held_amount >= 0 AND available_amount + reserved_amount + refund_held_amount <= granted_amount)");
    }

    private void ensureReferenceRecoverySchema() {
        jdbcTemplate.execute("ALTER TABLE credit_events ADD COLUMN IF NOT EXISTS reference_recovery_state varchar(32)");
        jdbcTemplate.execute("ALTER TABLE credit_events ADD COLUMN IF NOT EXISTS reference_recovery_claim_token uuid");
        jdbcTemplate.execute("ALTER TABLE credit_events ADD COLUMN IF NOT EXISTS reference_recovery_claimed_at timestamp");
        jdbcTemplate.execute("ALTER TABLE credit_events ADD COLUMN IF NOT EXISTS reference_recovery_attempt_count integer NOT NULL DEFAULT 0");
        jdbcTemplate.execute("ALTER TABLE credit_events ADD COLUMN IF NOT EXISTS reference_recovery_terminal_at timestamp");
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
                "--set", "expected_database=" + POSTGRES.getDatabaseName());

        assertThat(rejected.getExitCode()).isEqualTo(3);
        assertThat(userCreditRepository.findById(userId)).isPresent();

        jdbcTemplate.execute("ALTER DATABASE " + POSTGRES.getDatabaseName() + " SET app.credit_reset_marker = 'test'");
        org.testcontainers.containers.Container.ExecResult accepted = executePsql(
                resetPath,
                "/tmp/dev-test-credit-reset.sql",
                "--set", "credit_reset_confirmation=RESET_DEV_TEST_CREDITS",
                "--set", "expected_database=" + POSTGRES.getDatabaseName());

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
                .grantedAmount(3_000L)
                .availableAmount(3_000L)
                .grantedAt(LocalDateTime.now())
                .build();
    }

    private CreditEvent grantEvent(UUID userId, String idempotencyKey) {
        return CreditEvent.builder()
                .eventId(UUID.randomUUID())
                .userId(userId)
                .eventType(CreditEventType.GRANT)
                .status(CreditEventStatus.SETTLED)
                .requestedAmount(3_000L)
                .committedAmount(3_000L)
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

    private CreditBucket addBucket(UUID userId, CreditBucketType type, long amount, LocalDateTime expiresAt) {
        UserCredit wallet = userCreditRepository.findByIdForUpdate(userId).orElseThrow();
        wallet.addBalance(amount, null);
        return creditBucketRepository.saveAndFlush(CreditBucket.builder()
                .bucketId(UUID.randomUUID()).userId(userId).bucketType(type)
                .grantKey(type + ":test:" + UUID.randomUUID()).grantedAmount(amount)
                .availableAmount(amount).reservedAmount(0L).grantedAt(LocalDateTime.now())
                .expiresAt(expiresAt).build());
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
