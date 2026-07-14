package com.java.bukae.user.service.purchase;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.config.JpaConfig;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.config.BillingProperties;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.credit.*;
import com.java.bukae.user.entity.purchase.*;
import com.java.bukae.user.entity.subscription.*;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.credit.*;
import com.java.bukae.user.repository.purchase.TopUpPurchaseRepository;
import com.java.bukae.user.repository.subscription.*;
import com.java.bukae.user.service.billing.CreditPolicyCatalogV1;
import com.java.bukae.user.service.credit.*;
import com.java.bukae.user.service.payment.ManualPaymentAdapter;
import com.java.bukae.user.service.payment.PaymentSnapshot;
import com.java.bukae.user.service.payment.PaymentStatus;
import com.java.bukae.user.service.subscription.LocalSubscriptionActivationService;
import com.java.bukae.user.service.subscription.SubscriptionActivationResult;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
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
import org.testcontainers.utility.MountableFile;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.*;

@Tag("postgres")
@DataJpaTest
@ActiveProfiles("test")
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@Import({JpaConfig.class, ApplicationClockConfig.class, CreditPolicyCatalogV1.class,
        BetaCreditGrantService.class, CreditGrantService.class, CreditReservationService.class,
        CreditLedgerService.class, LocalSubscriptionActivationService.class,
        TopUpEligibilityService.class, TopUpPurchaseTransactionService.class,
        TopUpPurchaseApplicationService.class, ManualPaymentAdapter.class,
        TopUpPurchasePersistencePostgresTest.BillingTestConfig.class})
class TopUpPurchasePersistencePostgresTest {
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

    @Autowired UserRepository userRepository;
    @Autowired SubscriptionRepository subscriptionRepository;
    @Autowired LocalSubscriptionActivationService activationService;
    @Autowired TopUpPurchaseApplicationService purchaseService;
    @Autowired TopUpPurchaseTransactionService transactionService;
    @Autowired TopUpPurchaseRepository purchaseRepository;
    @Autowired ManualPaymentAdapter paymentAdapter;
    @Autowired CreditLedgerService creditLedgerService;
    @Autowired CreditBucketRepository bucketRepository;
    @Autowired CreditEventRepository eventRepository;
    @Autowired CreditAllocationRepository allocationRepository;
    @Autowired UserCreditRepository walletRepository;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired PlatformTransactionManager transactionManager;

    @Test
    @Order(1)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void phase3aFixture_shouldUpgradeToPhase3cValidateCrudAndPreserveData() throws Exception {
        jdbcTemplate.execute("DROP TABLE IF EXISTS top_up_purchases CASCADE");
        jdbcTemplate.execute("""
                CREATE TABLE top_up_purchases (
                    purchase_id text, user_id text, qualifying_subscription_id text, status text,
                    policy_version text, price_krw text, credit_amount text, idempotency_key text,
                    payment_reference text, paid_at text, refunded_at text, version text,
                    created_at text, updated_at text)
                """);
        Path phase3c = Path.of(System.getProperty("user.dir"), "..", "ops", "database",
                "2026-07-14-credit-policy-v1-phase3c-top-up.sql").normalize();
        assertThat(executePsql(phase3c, "/tmp/phase3c-incompatible.sql").getExitCode()).isNotZero();
        jdbcTemplate.execute("DROP TABLE top_up_purchases CASCADE");
        Path phase3a = Path.of(System.getProperty("user.dir"), "..", "ops", "database",
                "2026-07-14-credit-policy-v1-phase3a-subscriptions.sql").normalize();
        assertThat(executePsql(phase3a, "/tmp/phase3a-before-phase3c.sql").getExitCode()).isZero();

        UUID userId = createUser("migration");
        SubscriptionActivationResult active = activationService.activate(userId, ProductCode.PRO_MONTHLY);
        creditLedgerService.grantTopUp(userId, UUID.randomUUID(), 7_000L, LocalDateTime.now());
        long balance = walletRepository.findById(userId).orElseThrow().getBalance();

        var result = executePsql(phase3c, "/tmp/phase3c-top-up.sql");
        assertThat(result.getExitCode()).withFailMessage(result.getStderr()).isZero();
        validatePhase3cSchema();

        assertThat(subscriptionRepository.findById(active.subscription().getSubscriptionId())).isPresent();
        assertThat(walletRepository.findById(userId).orElseThrow().getBalance()).isEqualTo(balance);
        TopUpPurchase purchase = purchaseService.request(userId, "migration:" + UUID.randomUUID());
        assertThat(purchaseRepository.findById(purchase.getPurchaseId())).isPresent();
        assertThatThrownBy(() -> purchaseRepository.saveAndFlush(TopUpPurchase.builder()
                .purchaseId(UUID.randomUUID()).userId(userId)
                .qualifyingSubscriptionId(active.subscription().getSubscriptionId())
                .status(TopUpPurchaseStatus.CREATED).policyVersion("v1")
                .priceKrw(10_000L).creditAmount(7_000L).idempotencyKey("duplicate-payment:" + UUID.randomUUID())
                .paymentReference(purchase.getPaymentReference()).build())).isInstanceOf(Exception.class);
        assertThatThrownBy(() -> jdbcTemplate.update("""
                INSERT INTO top_up_purchases (purchase_id,user_id,qualifying_subscription_id,status,policy_version,
                    price_krw,credit_amount,idempotency_key,version,created_at,updated_at)
                VALUES (?, ?, ?, 'CREATED', 'v1', 9999, 7000, ?, 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """, UUID.randomUUID(), userId, active.subscription().getSubscriptionId(), "bad:" + UUID.randomUUID()))
                .isInstanceOf(Exception.class);
    }

    @Test
    @Order(2)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void eligibility_shouldAllowActiveAndEntitledCancellationButRejectAllTerminalOrExpiredStates() {
        UUID active = eligibleUser("active", SubscriptionStatus.ACTIVE, LocalDateTime.now().minusDays(1), LocalDateTime.now().plusDays(1));
        UUID cancelled = eligibleUser("cancelled", SubscriptionStatus.CANCEL_SCHEDULED, LocalDateTime.now().minusDays(1), LocalDateTime.now().plusDays(1));
        assertThat(purchaseService.request(active, "active:" + UUID.randomUUID())).isNotNull();
        assertThat(purchaseService.request(cancelled, "cancelled:" + UUID.randomUUID())).isNotNull();

        List<UUID> rejected = List.of(
                createUser("beta-only"),
                eligibleUser("ended", SubscriptionStatus.ENDED, LocalDateTime.now().minusDays(2), LocalDateTime.now().minusDays(1)),
                eligibleUser("refunded", SubscriptionStatus.REFUNDED, LocalDateTime.now().minusDays(1), LocalDateTime.now().plusDays(1)),
                eligibleUser("expired-active", SubscriptionStatus.ACTIVE, LocalDateTime.now().minusDays(2), LocalDateTime.now().minusDays(1)));
        for (UUID userId : rejected) {
            assertThatThrownBy(() -> purchaseService.request(userId, "reject:" + UUID.randomUUID()))
                    .isInstanceOf(BusinessException.class)
                    .extracting(error -> ((BusinessException) error).getErrorCode())
                    .isEqualTo(ErrorCode.TOP_UP_NOT_ELIGIBLE);
        }
    }

    @Test
    @Order(3)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void concurrentRequest_shouldUseOnePurchaseForOneIdempotencyKey() throws Exception {
        UUID userId = createUser("request-idempotency");
        activationService.activate(userId, ProductCode.PRO_MONTHLY);
        String key = "same:" + UUID.randomUUID();
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<UUID> first = executor.submit(() -> { start.await(); return purchaseService.request(userId, key).getPurchaseId(); });
            Future<UUID> second = executor.submit(() -> { start.await(); return purchaseService.request(userId, key).getPurchaseId(); });
            start.countDown();
            assertThat(first.get()).isEqualTo(second.get());
        }
        assertThat(purchaseRepository.findAll().stream().filter(purchase -> purchase.getIdempotencyKey().equals(key))).hasSize(1);
    }

    @Test
    @Order(4)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void settlement_shouldGrantOnceWithoutExpiryAndPreservePlanBetaTopUpFifo() throws Exception {
        UUID userId = createUser("settlement");
        SubscriptionActivationResult active = activationService.activate(userId, ProductCode.PRO_MONTHLY);
        TopUpPurchase purchase = purchaseService.request(userId, "settle:" + UUID.randomUUID());
        paymentAdapter.markPaid(purchase.getPaymentReference());
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<UUID> first = executor.submit(() -> { start.await(); return purchaseService.settle(purchase.getPurchaseId(), purchase.getPaymentReference()).getEventId(); });
            Future<UUID> second = executor.submit(() -> { start.await(); return purchaseService.settle(purchase.getPurchaseId(), purchase.getPaymentReference()).getEventId(); });
            start.countDown();
            assertThat(first.get()).isEqualTo(second.get());
        }
        List<CreditBucket> topUps = bucketRepository.findByUserId(userId).stream()
                .filter(bucket -> bucket.getBucketType() == CreditBucketType.TOP_UP).toList();
        assertThat(topUps).singleElement().satisfies(bucket -> {
            assertThat(bucket.getGrantedAmount()).isEqualTo(7_000L);
            assertThat(bucket.getExpiresAt()).isNull();
        });
        assertThat(eventRepository.findByIdempotencyKey("topup:v1:" + purchase.getPurchaseId())).isPresent();

        UUID periodId = UUID.randomUUID();
        creditLedgerService.grantPlan(userId, active.subscription().getSubscriptionId(), 99, periodId, 7_000L, LocalDateTime.now());
        UUID reference = UUID.randomUUID();
        CreditEvent reservation = creditLedgerService.reserve(userId, 10_500L, "fifo:" + reference, reference, "FIFO");
        List<CreditBucketType> types = new TransactionTemplate(transactionManager).execute(status ->
                allocationRepository.findByCreditEventIdForUpdate(reservation.getEventId()).stream()
                        .map(allocation -> bucketRepository.findById(allocation.getCreditBucketId()).orElseThrow().getBucketType())
                        .toList());
        assertThat(types).containsExactly(CreditBucketType.PRO_PLAN, CreditBucketType.BETA, CreditBucketType.TOP_UP);
    }

    @Test
    @Order(5)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void refund_shouldRejectCommittedOrReservedButAllowSystemFullRelease() {
        TopUpPurchase committed = paidPurchase("committed");
        UUID committedReference = UUID.randomUUID();
        creditLedgerService.reserve(committed.getUserId(), 3_001L, "used:" + committedReference, committedReference, "used");
        creditLedgerService.commit(committedReference);
        paymentAdapter.markRefunded(committed.getPaymentReference());
        assertRefundRejected(committed);

        TopUpPurchase reserved = paidPurchase("reserved");
        UUID reservedReference = UUID.randomUUID();
        creditLedgerService.reserve(reserved.getUserId(), 3_001L, "reserved:" + reservedReference, reservedReference, "reserved");
        paymentAdapter.markRefunded(reserved.getPaymentReference());
        assertRefundRejected(reserved);

        TopUpPurchase released = paidPurchase("released");
        UUID releasedReference = UUID.randomUUID();
        creditLedgerService.reserve(released.getUserId(), 3_001L, "released:" + releasedReference, releasedReference, "released");
        creditLedgerService.releaseSystemFailure(releasedReference);
        paymentAdapter.markRefunded(released.getPaymentReference());
        purchaseService.refund(released.getPurchaseId(), released.getPaymentReference());
        assertThat(purchaseRepository.findById(released.getPurchaseId()).orElseThrow().getStatus())
                .isEqualTo(TopUpPurchaseStatus.REFUNDED);
        assertThat(bucketRepository.findByGrantKey("topup:v1:" + released.getPurchaseId()).orElseThrow().getAvailableAmount()).isZero();
        assertThat(walletRepository.findById(released.getUserId()).orElseThrow().getBalance()).isEqualTo(3_000L);
    }

    @Test
    @Order(6)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void refundAndLateSettlementRace_shouldEndRefundedWithoutDuplicateLedger() throws Exception {
        TopUpPurchase purchase = paidPurchase("race");
        paymentAdapter.markRefunded(purchase.getPaymentReference());
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<?> settle = executor.submit(() -> { start.await(); return purchaseService.settle(purchase.getPurchaseId(), purchase.getPaymentReference()); });
            Future<?> refund = executor.submit(() -> { start.await(); return purchaseService.refund(purchase.getPurchaseId(), purchase.getPaymentReference()); });
            start.countDown();
            assertThatThrownBy(settle::get).hasCauseInstanceOf(BusinessException.class);
            refund.get();
        }
        assertThat(purchaseRepository.findById(purchase.getPurchaseId()).orElseThrow().getStatus())
                .isEqualTo(TopUpPurchaseStatus.REFUNDED);
        assertThat(eventRepository.findByIdempotencyKey("topup:v1:" + purchase.getPurchaseId())).isPresent();
        assertThat(eventRepository.findByIdempotencyKey("topup-refund:v1:" + purchase.getPurchaseId())).isPresent();
    }

    @Test
    @Order(7)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void eligibilityRace_shouldRevalidateAfterSubscriptionLockAndRejectEndedWinner() throws Exception {
        UUID userId = createUser("eligibility-race");
        SubscriptionActivationResult active = activationService.activate(userId, ProductCode.PRO_MONTHLY);
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch requestStarted = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<?> ending = executor.submit(() -> {
                new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                    Subscription subscription = subscriptionRepository.findByIdForUpdate(active.subscription().getSubscriptionId()).orElseThrow();
                    locked.countDown();
                    try { requestStarted.await(); } catch (InterruptedException exception) { throw new RuntimeException(exception); }
                    subscription.end();
                });
                return null;
            });
            locked.await();
            Future<?> request = executor.submit(() -> {
                requestStarted.countDown();
                return purchaseService.request(userId, "race:" + UUID.randomUUID());
            });
            ending.get();
            assertThatThrownBy(request::get).hasCauseInstanceOf(BusinessException.class);
        }
        assertThat(purchaseRepository.findAll()).noneMatch(purchase -> purchase.getUserId().equals(userId));
    }

    @Test
    @Order(8)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void paidTopUpBucket_shouldRemainUsableAfterSubscriptionEnds() {
        TopUpPurchase purchase = paidPurchase("ended-use");
        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                subscriptionRepository.findByIdForUpdate(purchase.getQualifyingSubscriptionId()).orElseThrow().end());
        UUID reference = UUID.randomUUID();
        creditLedgerService.reserve(purchase.getUserId(), 3_001L, "ended-use:" + reference, reference, "ended use");
        creditLedgerService.commit(reference);
        assertThat(bucketRepository.findByGrantKey("topup:v1:" + purchase.getPurchaseId()).orElseThrow().getAvailableAmount())
                .isEqualTo(6_999L);
    }

    @Test
    @Order(9)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void failedCallbackAfterPaid_shouldReturnPaymentConflictInsteadOfRawStateException() {
        TopUpPurchase purchase = paidPurchase("late-failure");
        PaymentSnapshot failed = new PaymentSnapshot(PaymentStatus.FAILED, 10_000L, "KRW");
        assertThatThrownBy(() -> transactionService.fail(
                purchase.getPurchaseId(), purchase.getPaymentReference(), failed))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode())
                .isEqualTo(ErrorCode.PAYMENT_STATE_CONFLICT);
    }

    private TopUpPurchase paidPurchase(String prefix) {
        UUID userId = createUser(prefix);
        activationService.activate(userId, ProductCode.PRO_MONTHLY);
        TopUpPurchase purchase = purchaseService.request(userId, prefix + ":" + UUID.randomUUID());
        paymentAdapter.markPaid(purchase.getPaymentReference());
        purchaseService.settle(purchase.getPurchaseId(), purchase.getPaymentReference());
        return purchaseRepository.findById(purchase.getPurchaseId()).orElseThrow();
    }

    private void assertRefundRejected(TopUpPurchase purchase) {
        assertThatThrownBy(() -> purchaseService.refund(purchase.getPurchaseId(), purchase.getPaymentReference()))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode())
                .isEqualTo(ErrorCode.TOP_UP_REFUND_NOT_ALLOWED);
        assertThat(purchaseRepository.findById(purchase.getPurchaseId()).orElseThrow().getStatus())
                .isEqualTo(TopUpPurchaseStatus.PAID);
    }

    private UUID eligibleUser(String prefix, SubscriptionStatus status, LocalDateTime start, LocalDateTime end) {
        UUID userId = createUser(prefix);
        subscriptionRepository.saveAndFlush(Subscription.builder()
                .subscriptionId(UUID.randomUUID()).userId(userId).productCode(ProductCode.PRO_MONTHLY)
                .status(status).serviceStartAt(start).serviceEndAt(end).totalPriceKrw(13_800L)
                .monthlyCredits(7_000L).termMonths(1).periodCount(1).refundPerPeriodKrw(13_800L)
                .policyVersion("v1").build());
        return userId;
    }

    private UUID createUser(String prefix) {
        String suffix = UUID.randomUUID().toString();
        return userRepository.saveAndFlush(User.builder().email(prefix + "-" + suffix + "@test.local")
                .name("Top-up Test").provider("test").providerId(suffix).build()).getId();
    }

    private void validatePhase3cSchema() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        LocalContainerEntityManagerFactoryBean factory = new LocalContainerEntityManagerFactoryBean();
        factory.setPersistenceUnitName("phase3c-schema-validation");
        factory.setDataSource(dataSource);
        factory.setPackagesToScan("com.java.bukae.user.entity.credit", "com.java.bukae.user.entity.subscription",
                "com.java.bukae.user.entity.purchase");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "validate",
                "hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect",
                "hibernate.physical_naming_strategy", "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
        factory.afterPropertiesSet();
        assertThat(factory.getObject()).isNotNull();
        factory.destroy();
    }

    private org.testcontainers.containers.Container.ExecResult executePsql(Path host, String container) throws Exception {
        POSTGRES.copyFileToContainer(MountableFile.forHostPath(host), container);
        List<String> command = new ArrayList<>(List.of("env", "PGPASSWORD=" + POSTGRES.getPassword(), "psql",
                "-U", POSTGRES.getUsername(), "-d", POSTGRES.getDatabaseName(),
                "--set", "ON_ERROR_STOP=1", "--file", container));
        return POSTGRES.execInContainer(command.toArray(String[]::new));
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class BillingTestConfig {
        @Bean BillingProperties billingProperties() { return new BillingProperties(true, "manual"); }
    }
}
