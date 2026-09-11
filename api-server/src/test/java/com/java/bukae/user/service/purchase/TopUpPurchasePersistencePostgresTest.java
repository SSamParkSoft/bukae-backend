package com.java.bukae.user.service.purchase;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.config.JpaConfig;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.config.BillingProperties;
import com.java.bukae.user.config.TossPaymentsProperties;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.credit.*;
import com.java.bukae.user.entity.purchase.*;
import com.java.bukae.user.entity.billing.BillingCheckoutSession;
import com.java.bukae.user.entity.billing.BillingCheckoutStatus;
import com.java.bukae.user.entity.billing.BillingFlow;
import com.java.bukae.user.entity.billing.BillingProductCode;
import com.java.bukae.user.entity.billing.PaymentTransaction;
import com.java.bukae.user.entity.billing.PaymentTransactionStatus;
import com.java.bukae.user.entity.subscription.*;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.credit.*;
import com.java.bukae.user.repository.purchase.TopUpPurchaseRepository;
import com.java.bukae.user.repository.billing.BillingCheckoutSessionRepository;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.repository.subscription.*;
import com.java.bukae.user.service.billing.CreditPolicyCatalogV1;
import com.java.bukae.user.service.billing.BillingCheckoutService;
import com.java.bukae.user.service.credit.*;
import com.java.bukae.user.service.payment.ManualPaymentAdapter;
import com.java.bukae.user.service.payment.BillingCustomerKeyFactory;
import com.java.bukae.user.service.payment.PaymentSnapshot;
import com.java.bukae.user.service.payment.PaymentStatus;
import com.java.bukae.user.service.payment.TossPaymentResponse;
import com.java.bukae.user.service.payment.RefundOutcome;
import com.java.bukae.user.service.subscription.LocalSubscriptionActivationService;
import com.java.bukae.user.service.subscription.SubscriptionCancellationService;
import com.java.bukae.user.service.subscription.SubscriptionEndingItemService;
import com.java.bukae.user.service.subscription.SubscriptionActivationResult;
import com.java.bukae.user.service.account.AccountLifecycleFence;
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
        SubscriptionCancellationService.class, SubscriptionEndingItemService.class,
        TopUpEligibilityService.class, TopUpPurchaseTransactionService.class,
        TopUpPurchaseApplicationService.class, ManualPaymentAdapter.class,
        TopUpPurchasePersistencePostgresTest.BillingTestConfig.class, AccountLifecycleFence.class,
        BillingCheckoutService.class, BillingCustomerKeyFactory.class})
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
    @Autowired BillingCheckoutService checkoutService;
    @Autowired TopUpPurchaseTransactionService transactionService;
    @Autowired TopUpPurchaseRepository purchaseRepository;
    @Autowired BillingCheckoutSessionRepository checkoutSessionRepository;
    @Autowired PaymentTransactionRepository paymentTransactionRepository;
    @Autowired ManualPaymentAdapter paymentAdapter;
    @Autowired CreditLedgerService creditLedgerService;
    @Autowired CreditBucketRepository bucketRepository;
    @Autowired CreditEventRepository eventRepository;
    @Autowired CreditAllocationRepository allocationRepository;
    @Autowired UserCreditRepository walletRepository;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired SubscriptionCancellationService cancellationService;
    @Autowired SubscriptionEndingItemService endingItemService;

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
        UUID legacyPurchaseId = UUID.randomUUID();
        String legacyPaymentReference = "legacy-payment:" + legacyPurchaseId;
        jdbcTemplate.update("""
                INSERT INTO top_up_purchases (purchase_id,user_id,qualifying_subscription_id,status,policy_version,
                    price_krw,credit_amount,idempotency_key,payment_reference,version,created_at,updated_at)
                VALUES (?, ?, ?, 'CREATED', 'v1', 10000, 7000, ?, ?, 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """, legacyPurchaseId, userId, active.subscription().getSubscriptionId(),
                "legacy-purchase:" + legacyPurchaseId, legacyPaymentReference);
        jdbcTemplate.execute("ALTER TABLE credit_buckets DROP CONSTRAINT IF EXISTS credit_buckets_check, DROP CONSTRAINT IF EXISTS ck_credit_buckets_amounts_phase3c");
        jdbcTemplate.execute("ALTER TABLE credit_buckets DROP COLUMN refund_held_amount");
        jdbcTemplate.execute("ALTER TABLE credit_buckets ADD CONSTRAINT ck_credit_buckets_amounts CHECK (granted_amount > 0 AND available_amount >= 0 AND reserved_amount >= 0 AND available_amount + reserved_amount <= granted_amount)");
        Path sagaFix = Path.of(System.getProperty("user.dir"), "..", "ops", "database",
                "2026-07-14-credit-policy-v1-phase3c-refund-saga-fix.sql").normalize();
        var sagaUpgrade = executePsql(sagaFix, "/tmp/phase3c-refund-saga-fix.sql");
        assertThat(sagaUpgrade.getExitCode()).withFailMessage(sagaUpgrade.getStderr()).isZero();
        Path phase3d = Path.of(System.getProperty("user.dir"), "..", "ops", "database",
                "2026-07-14-credit-policy-v1-phase3d-subscription-lifecycle.sql").normalize();
        var phase3dUpgrade = executePsql(phase3d, "/tmp/phase3d-subscription-lifecycle.sql");
        assertThat(phase3dUpgrade.getExitCode()).withFailMessage(phase3dUpgrade.getStderr()).isZero();
        Path dualPrice = Path.of(System.getProperty("user.dir"), "..", "ops", "database",
                "2026-07-27-credit-policy-v1-top-up-dual-price.sql").normalize();
        var dualPriceUpgrade = executePsql(dualPrice, "/tmp/credit-policy-v1-top-up-dual-price.sql");
        assertThat(dualPriceUpgrade.getExitCode()).withFailMessage(dualPriceUpgrade.getStderr()).isZero();
        Path servicePassMigration = Path.of(System.getProperty("user.dir"), "..", "ops", "database",
                "2026-09-11-service-pass-7000.sql").normalize();
        var servicePassUpgrade = executePsql(servicePassMigration, "/tmp/service-pass-7000.sql");
        assertThat(servicePassUpgrade.getExitCode()).withFailMessage(servicePassUpgrade.getStderr()).isZero();
        Path servicePassVerification = Path.of(System.getProperty("user.dir"), "..", "ops", "database",
                "2026-09-11-service-pass-7000-verification.sql").normalize();
        var servicePassVerificationResult = executePsql(servicePassVerification, "/tmp/service-pass-7000-verification.sql");
        assertThat(servicePassVerificationResult.getExitCode())
                .withFailMessage(servicePassVerificationResult.getStderr()).isZero();
        Path oneTimeRefund = Path.of(System.getProperty("user.dir"), "..", "ops", "database",
                "2026-09-11-one-time-refund.sql").normalize();
        var oneTimeRefundUpgrade = executePsql(oneTimeRefund, "/tmp/one-time-refund.sql");
        assertThat(oneTimeRefundUpgrade.getExitCode()).withFailMessage(oneTimeRefundUpgrade.getStderr()).isZero();
        var oneTimeRefundRerun = executePsql(oneTimeRefund, "/tmp/one-time-refund-rerun.sql");
        assertThat(oneTimeRefundRerun.getExitCode()).withFailMessage(oneTimeRefundRerun.getStderr()).isZero();
        Path oneTimeRefundVerification = Path.of(System.getProperty("user.dir"), "..", "ops", "database",
                "2026-09-11-one-time-refund-verification.sql").normalize();
        var oneTimeRefundVerificationResult = executePsql(oneTimeRefundVerification,
                "/tmp/one-time-refund-verification.sql");
        assertThat(oneTimeRefundVerificationResult.getExitCode())
                .withFailMessage(oneTimeRefundVerificationResult.getStderr()).isZero();
        validatePhase3cSchema();
        TopUpPurchase purchase = purchaseRepository.findById(legacyPurchaseId).orElseThrow();
        assertThat(purchase.getPaymentReference()).isEqualTo(legacyPaymentReference);
        assertThat(purchase.getStatus()).isEqualTo(TopUpPurchaseStatus.CREATED);
        assertThat(purchase.getPriceKrw()).isEqualTo(10_000L);
        assertThat(purchase.getCreditAmount()).isEqualTo(7_000L);
        assertThat(purchase.getRefundProviderStatus()).isNull();
        assertThat(subscriptionRepository.findById(active.subscription().getSubscriptionId())).isPresent();
        assertThat(walletRepository.findById(userId).orElseThrow().getBalance()).isEqualTo(balance);

        UUID newPurchaseId = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO top_up_purchases (purchase_id,user_id,qualifying_subscription_id,status,policy_version,
                    price_krw,credit_amount,idempotency_key,version,created_at,updated_at)
                VALUES (?, ?, ?, 'CREATED', 'v1', 9900, 7000, ?, 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """, newPurchaseId, userId, active.subscription().getSubscriptionId(),
                "new-dual-price:" + newPurchaseId);
        TopUpPurchase newPurchase = purchaseRepository.findById(newPurchaseId).orElseThrow();
        assertThat(newPurchase.getPriceKrw()).isEqualTo(9_900L);
        assertThat(newPurchase.getCreditAmount()).isEqualTo(7_000L);
        String snapshotConstraint = jdbcTemplate.queryForObject("""
                SELECT pg_get_constraintdef(oid)
                FROM pg_constraint
                WHERE conrelid = 'public.top_up_purchases'::regclass
                  AND conname = 'ck_top_up_purchases_snapshot'
                """, String.class);
        assertThat(snapshotConstraint).contains("9900", "10000", "7000", "v1");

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
        assertTopUpSnapshotRejected(userId, active.subscription().getSubscriptionId(), 9900, 7001, "v1");
        assertTopUpSnapshotRejected(userId, active.subscription().getSubscriptionId(), 9900, 7000, "v2");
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
    void settlement_shouldGrantOnceWithOneMonthExpiryAndPreservePlanBetaTopUpFifo() throws Exception {
        UUID userId = createUser("settlement");
        SubscriptionActivationResult active = activationService.activate(userId, ProductCode.PRO_MONTHLY);
        TopUpPurchase purchase = purchaseService.request(userId, "settle:" + UUID.randomUUID());
        paymentAdapter.markPaid(purchase.getPaymentReference());
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<UUID> first = executor.submit(() -> { start.await(); return purchaseService.settle(purchase.getPurchaseId(), purchase.getPaymentReference()).orElseThrow().getEventId(); });
            Future<UUID> second = executor.submit(() -> { start.await(); return purchaseService.settle(purchase.getPurchaseId(), purchase.getPaymentReference()).orElseThrow().getEventId(); });
            start.countDown();
            assertThat(first.get()).isEqualTo(second.get());
        }
        List<CreditBucket> topUps = bucketRepository.findByUserId(userId).stream()
                .filter(bucket -> bucket.getBucketType() == CreditBucketType.TOP_UP).toList();
        LocalDateTime paidAt = purchaseRepository.findById(purchase.getPurchaseId()).orElseThrow().getPaidAt();
        assertThat(topUps).singleElement().satisfies(bucket -> {
            assertThat(bucket.getGrantedAmount()).isEqualTo(7_000L);
            assertThat(bucket.getExpiresAt()).isEqualTo(paidAt.plusMonths(1));
        });
        assertThat(eventRepository.findByIdempotencyKey("topup:v1:" + purchase.getPurchaseId())).isPresent();

        UUID periodId = UUID.randomUUID();
        LocalDateTime grantedAt = LocalDateTime.now();
        creditLedgerService.grantPlan(userId, active.subscription().getSubscriptionId(), 99, periodId, 7_000L,
                grantedAt.plusMonths(1), grantedAt);
        UUID reference = UUID.randomUUID();
        CreditEvent reservation = creditLedgerService.reserve(userId, 8_000L, "fifo:" + reference, reference, "FIFO");
        List<CreditBucketType> types = new TransactionTemplate(transactionManager).execute(status ->
                allocationRepository.findByCreditEventIdForUpdate(reservation.getEventId()).stream()
                        .map(allocation -> bucketRepository.findById(allocation.getCreditBucketId()).orElseThrow().getBucketType())
                        .toList());
        assertThat(types).containsExactly(CreditBucketType.BETA, CreditBucketType.TOP_UP);
    }

    @Test
    @Order(10)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void tossOneTimeCheckout_shouldClaimFinalizeAndGrantExactlyOnce() {
        UUID userId = createUser("toss-top-up");
        SubscriptionActivationResult active = activationService.activate(userId, ProductCode.PRO_MONTHLY);
        UUID sessionId = UUID.randomUUID();
        String orderId = "bukae_topup_" + UUID.randomUUID().toString().replace("-", "");
        LocalDateTime now = LocalDateTime.now();
        BillingCheckoutSession session = checkoutSessionRepository.save(BillingCheckoutSession.builder()
                .checkoutSessionId(sessionId).userId(userId).productCode(BillingProductCode.TOP_UP_7000)
                .flow(BillingFlow.ONE_TIME_PAYMENT).provider("TOSS").customerKey("customer-key")
                .providerOrderId(orderId).amountKrw(9_900L).currency("KRW")
                .idempotencyKey("toss-checkout:" + sessionId).status(BillingCheckoutStatus.CREATED)
                .expiresAt(now.plusMinutes(30)).build());
        TopUpPurchase purchase = purchaseRepository.save(TopUpPurchase.builder()
                .purchaseId(UUID.randomUUID()).userId(userId)
                .qualifyingSubscriptionId(active.subscription().getSubscriptionId())
                .status(TopUpPurchaseStatus.CREATED).policyVersion("v1")
                .priceKrw(9_900L).creditAmount(7_000L)
                .idempotencyKey("billing-checkout:" + sessionId).build());

        TopUpPurchaseTransactionService.OneTimeClaim claim = transactionService.claimBillingPayment(
                userId, sessionId, orderId, 9_900L, now);
        assertThat(claim.outcome()).isEqualTo(TopUpPurchaseTransactionService.OneTimeOutcome.CLAIMED);

        TossPaymentResponse approved = new TossPaymentResponse(
                "toss-payment-key", orderId, "DONE", 9_900L, "KRW", null, null);
        TopUpPurchaseTransactionService.OneTimeSettlement settled = transactionService.settleBillingPayment(
                userId, sessionId, orderId, 9_900L, approved, now);
        assertThat(settled.outcome()).isEqualTo(TopUpPurchaseTransactionService.OneTimeOutcome.PAID);
        assertThat(settled.grantedCredits()).isEqualTo(7_000L);

        TopUpPurchaseTransactionService.OneTimeSettlement duplicate = transactionService.settleBillingPayment(
                userId, sessionId, orderId, 9_900L, approved, now.plusSeconds(1));
        assertThat(duplicate.outcome()).isEqualTo(TopUpPurchaseTransactionService.OneTimeOutcome.PAID);
        assertThat(duplicate.grantedCredits()).isEqualTo(7_000L);
        assertThat(checkoutSessionRepository.findById(sessionId).orElseThrow().getStatus())
                .isEqualTo(BillingCheckoutStatus.PAID);
        assertThat(purchaseRepository.findById(purchase.getPurchaseId()).orElseThrow().getStatus())
                .isEqualTo(TopUpPurchaseStatus.PAID);
        PaymentTransaction payment = paymentTransactionRepository.findByProviderOrderId(orderId).orElseThrow();
        assertThat(payment.getStatus()).isEqualTo(PaymentTransactionStatus.PAID);
        assertThat(payment.getTopUpPurchaseId()).isEqualTo(purchase.getPurchaseId());
        assertThat(payment.getPaymentReference()).isEqualTo("toss-payment-key");
        LocalDateTime paidAt = purchaseRepository.findById(purchase.getPurchaseId()).orElseThrow().getPaidAt();
        assertThat(bucketRepository.findByGrantKey("topup:v1:" + purchase.getPurchaseId()).orElseThrow())
                .satisfies(bucket -> {
                    assertThat(bucket.getGrantedAmount()).isEqualTo(7_000L);
                    assertThat(bucket.getExpiresAt()).isEqualTo(paidAt.plusMonths(1));
                });
        assertThat(eventRepository.findAll().stream()
                .filter(event -> ("topup:v1:" + purchase.getPurchaseId()).equals(event.getIdempotencyKey())))
                .hasSize(1);
    }

    @Test
    @Order(11)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void servicePassCheckoutAfterSubscriptionCancellation_shouldReuseTopUpSettlementAndPreserveNewProductCode() {
        UUID userId = createUser("service-pass");
        SubscriptionActivationResult active = activationService.activate(userId, ProductCode.PRO_MONTHLY);
        var checkout = checkoutService.createSession(
                userId, BillingProductCode.SERVICE_PASS_7000, "service-pass-cancelled-subscription");
        UUID sessionId = checkout.checkoutSessionId();
        String orderId = checkout.orderId();
        LocalDateTime now = LocalDateTime.now();
        TopUpPurchase purchase = purchaseRepository.findByIdempotencyKey("billing-checkout:" + sessionId)
                .orElseThrow();

        cancellationService.cancel(userId, active.subscription().getSubscriptionId());
        assertThat(transactionService.claimBillingPayment(userId, sessionId, orderId, 9_900L, now).outcome())
                .isEqualTo(TopUpPurchaseTransactionService.OneTimeOutcome.CLAIMED);
        TossPaymentResponse approved = new TossPaymentResponse(
                "service-pass-payment-key", orderId, "DONE", 9_900L, "KRW", null, null);
        TopUpPurchaseTransactionService.OneTimeSettlement settled = transactionService.settleBillingPayment(
                userId, sessionId, orderId, 9_900L, approved, now);
        assertThat(settled.outcome()).isEqualTo(TopUpPurchaseTransactionService.OneTimeOutcome.PAID);
        assertThat(settled.grantedCredits()).isEqualTo(7_000L);

        PaymentTransaction payment = paymentTransactionRepository.findByProviderOrderId(orderId).orElseThrow();
        assertThat(payment.getProductCode()).isEqualTo(BillingProductCode.SERVICE_PASS_7000);
        assertThat(payment.getTopUpPurchaseId()).isEqualTo(purchase.getPurchaseId());
        assertThat(bucketRepository.findByGrantKey("topup:v1:" + purchase.getPurchaseId()).orElseThrow().getExpiresAt())
                .isEqualTo(purchaseRepository.findById(purchase.getPurchaseId()).orElseThrow().getPaidAt().plusMonths(1));
        assertThat(transactionService.settleBillingPayment(
                userId, sessionId, orderId, 9_900L, approved, now.plusSeconds(1)).outcome())
                .isEqualTo(TopUpPurchaseTransactionService.OneTimeOutcome.PAID);
        TopUpRefundPreparation refund = transactionService.prepareRefund(
                purchase.getPurchaseId(), "service-pass-payment-key", now.plusSeconds(2));
        assertThat(transactionService.completeRefund(
                purchase.getPurchaseId(), "service-pass-payment-key", now.plusSeconds(3))).isNotNull();
        assertThat(refund.priceKrw()).isEqualTo(9_900L);
    }

    @Test
    @Order(12)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void servicePassCheckout_shouldAllowBetaAccountWithoutSubscriptionAndSpendCredits() {
        UUID userId = createUser("service-pass-beta");
        assertThatThrownBy(() -> checkoutService.createSession(
                userId, BillingProductCode.TOP_UP_7000, "topup-beta-checkout"))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode())
                .isEqualTo(ErrorCode.TOP_UP_NOT_ELIGIBLE);
        var checkout = checkoutService.createSession(
                userId, BillingProductCode.SERVICE_PASS_7000, "service-pass-beta-checkout");
        UUID sessionId = checkout.checkoutSessionId();
        String orderId = checkout.orderId();
        LocalDateTime now = LocalDateTime.now();
        TopUpPurchase purchase = purchaseRepository.findByIdempotencyKey("billing-checkout:" + sessionId)
                .orElseThrow();

        assertThat(transactionService.claimBillingPayment(userId, sessionId, orderId, 9_900L, now).outcome())
                .isEqualTo(TopUpPurchaseTransactionService.OneTimeOutcome.CLAIMED);
        TossPaymentResponse approved = new TossPaymentResponse(
                "service-pass-beta-payment-key", orderId, "DONE", 9_900L, "KRW", null, null);
        assertThat(transactionService.settleBillingPayment(
                userId, sessionId, orderId, 9_900L, approved, now).outcome())
                .isEqualTo(TopUpPurchaseTransactionService.OneTimeOutcome.PAID);
        assertThat(transactionService.settleBillingPayment(
                userId, sessionId, orderId, 9_900L, approved, now.plusSeconds(1)).outcome())
                .isEqualTo(TopUpPurchaseTransactionService.OneTimeOutcome.PAID);
        assertThatThrownBy(() -> transactionService.settle(
                purchase.getPurchaseId(), "service-pass-beta-payment-key",
                new PaymentSnapshot(PaymentStatus.PAID, 9_900L, "KRW"), now.plusSeconds(1)))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode())
                .isEqualTo(ErrorCode.NOT_FOUND);

        UUID analysisReference = UUID.randomUUID();
        creditLedgerService.reserve(userId, 3_300L, "service-pass-analysis:" + analysisReference,
                analysisReference, "analysis");
        creditLedgerService.commit(analysisReference);
        assertThat(bucketRepository.findByGrantKey("topup:v1:" + purchase.getPurchaseId()).orElseThrow()
                .getAvailableAmount()).isEqualTo(4_700L);
        assertThatThrownBy(() -> transactionService.prepareRefund(
                purchase.getPurchaseId(), "service-pass-beta-payment-key", now.plusSeconds(2)))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode())
                .isEqualTo(ErrorCode.TOP_UP_REFUND_NOT_ALLOWED);

        var refundableCheckout = checkoutService.createSession(
                userId, BillingProductCode.SERVICE_PASS_7000, "service-pass-beta-refund");
        UUID refundableSessionId = refundableCheckout.checkoutSessionId();
        String refundableOrderId = refundableCheckout.orderId();
        TopUpPurchase refundablePurchase = purchaseRepository.findByIdempotencyKey(
                        "billing-checkout:" + refundableSessionId).orElseThrow();
        assertThat(transactionService.claimBillingPayment(
                userId, refundableSessionId, refundableOrderId, 9_900L, now).outcome())
                .isEqualTo(TopUpPurchaseTransactionService.OneTimeOutcome.CLAIMED);
        TossPaymentResponse refundablePayment = new TossPaymentResponse(
                "service-pass-beta-refund-key", refundableOrderId, "DONE", 9_900L, "KRW", null, null);
        assertThat(transactionService.settleBillingPayment(
                userId, refundableSessionId, refundableOrderId, 9_900L, refundablePayment, now).outcome())
                .isEqualTo(TopUpPurchaseTransactionService.OneTimeOutcome.PAID);
        transactionService.prepareRefund(refundablePurchase.getPurchaseId(),
                "service-pass-beta-refund-key", now.plusSeconds(2));
        transactionService.completeRefund(refundablePurchase.getPurchaseId(),
                "service-pass-beta-refund-key", now.plusSeconds(3));
        assertThat(purchaseRepository.findById(refundablePurchase.getPurchaseId()).orElseThrow().getStatus())
                .isEqualTo(TopUpPurchaseStatus.REFUNDED);
    }

    @Test
    @Order(5)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void refund_shouldRejectCommittedOrReservedButAllowSystemFullRelease() {
        TopUpPurchase committed = paidPurchase("committed");
        UUID committedReference = UUID.randomUUID();
        creditLedgerService.reserve(committed.getUserId(), 1_001L, "used:" + committedReference, committedReference, "used");
        creditLedgerService.commit(committedReference);
        assertRefundRejected(committed);

        TopUpPurchase reserved = paidPurchase("reserved");
        UUID reservedReference = UUID.randomUUID();
        creditLedgerService.reserve(reserved.getUserId(), 1_001L, "reserved:" + reservedReference, reservedReference, "reserved");
        assertRefundRejected(reserved);

        TopUpPurchase released = paidPurchase("released");
        UUID releasedReference = UUID.randomUUID();
        creditLedgerService.reserve(released.getUserId(), 1_001L, "released:" + releasedReference, releasedReference, "released");
        creditLedgerService.releaseSystemFailure(releasedReference);
        paymentAdapter.setRefundOutcome(released.getPaymentReference(), RefundOutcome.SUCCEEDED);
        purchaseService.requestRefund(released.getPurchaseId(), released.getPaymentReference());
        assertThat(purchaseRepository.findById(released.getPurchaseId()).orElseThrow().getStatus())
                .isEqualTo(TopUpPurchaseStatus.REFUNDED);
        assertThat(bucketRepository.findByGrantKey("topup:v1:" + released.getPurchaseId()).orElseThrow().getAvailableAmount()).isZero();
        assertThat(walletRepository.findById(released.getUserId()).orElseThrow().getBalance()).isEqualTo(1_000L);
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
        TopUpPurchase refunded = purchaseRepository.findById(purchase.getPurchaseId()).orElseThrow();
        assertThat(eventRepository.findByIdempotencyKey(
                "topup-refund:v1:" + purchase.getPurchaseId() + ":" + refunded.getRefundAttemptId())).isPresent();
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
        creditLedgerService.reserve(purchase.getUserId(), 1_001L, "ended-use:" + reference, reference, "ended use");
        creditLedgerService.commit(reference);
        assertThat(bucketRepository.findByGrantKey("topup:v1:" + purchase.getPurchaseId()).orElseThrow().getAvailableAmount())
                .isEqualTo(6_999L);
    }

    @Test
    @Order(9)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void failedCallbackAfterPaid_shouldReturnPaymentConflictInsteadOfRawStateException() {
        TopUpPurchase purchase = paidPurchase("late-failure");
        PaymentSnapshot failed = new PaymentSnapshot(PaymentStatus.FAILED, 9_900L, "KRW");
        assertThatThrownBy(() -> transactionService.fail(
                purchase.getPurchaseId(), purchase.getPaymentReference(), failed))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode())
                .isEqualTo(ErrorCode.PAYMENT_STATE_CONFLICT);
    }

    @Test
    @Order(10)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void paidSettlement_shouldLockSubscriptionFirstAndPersistReviewWhenEndWins() throws Exception {
        UUID userId = createUser("settle-end-race");
        SubscriptionActivationResult active = activationService.activate(userId, ProductCode.PRO_MONTHLY);
        TopUpPurchase purchase = purchaseService.request(userId, "settle-end:" + UUID.randomUUID());
        paymentAdapter.markPaid(purchase.getPaymentReference());
        CountDownLatch subscriptionLocked = new CountDownLatch(1);
        CountDownLatch settleStarted = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<?> ending = executor.submit(() -> {
                new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                    Subscription subscription = subscriptionRepository.findByIdForUpdate(
                            active.subscription().getSubscriptionId()).orElseThrow();
                    subscriptionLocked.countDown();
                    try { settleStarted.await(); } catch (InterruptedException exception) { throw new RuntimeException(exception); }
                    subscription.end();
                });
                return null;
            });
            subscriptionLocked.await();
            Future<Optional<CreditEvent>> settlement = executor.submit(() -> {
                settleStarted.countDown();
                return purchaseService.settle(purchase.getPurchaseId(), purchase.getPaymentReference());
            });
            ending.get();
            assertThat(settlement.get()).isEmpty();
        }
        TopUpPurchase reviewed = purchaseRepository.findById(purchase.getPurchaseId()).orElseThrow();
        assertThat(reviewed.getStatus()).isEqualTo(TopUpPurchaseStatus.REVIEW_REQUIRED);
        assertThat(reviewed.getPaidAt()).isNotNull();
        assertThat(bucketRepository.findByGrantKey("topup:v1:" + purchase.getPurchaseId())).isEmpty();
        assertThat(eventRepository.findByIdempotencyKey("topup:v1:" + purchase.getPurchaseId())).isEmpty();
    }

    @Test
    @Order(11)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void refundSaga_shouldCompensateFailureAndKeepUnknownHeldUntilSuccessfulRetry() {
        TopUpPurchase failed = paidPurchase("refund-failed");
        paymentAdapter.setRefundOutcome(failed.getPaymentReference(), RefundOutcome.FAILED);
        CreditEvent compensated = purchaseService.requestRefund(failed.getPurchaseId(), failed.getPaymentReference());
        assertThat(compensated.getSettlementReason()).isEqualTo(CreditSettlementReason.CANCELLED);
        assertThat(purchaseRepository.findById(failed.getPurchaseId()).orElseThrow().getStatus())
                .isEqualTo(TopUpPurchaseStatus.PAID);
        assertThat(bucketRepository.findByGrantKey("topup:v1:" + failed.getPurchaseId()).orElseThrow())
                .satisfies(bucket -> {
                    assertThat(bucket.getAvailableAmount()).isEqualTo(7_000L);
                    assertThat(bucket.getRefundHeldAmount()).isZero();
                });
        assertThat(walletRepository.findById(failed.getUserId()).orElseThrow().getBalance()).isEqualTo(8_000L);
        paymentAdapter.setRefundOutcome(failed.getPaymentReference(), RefundOutcome.SUCCEEDED);
        purchaseService.requestRefund(failed.getPurchaseId(), failed.getPaymentReference());
        assertThat(purchaseRepository.findById(failed.getPurchaseId()).orElseThrow().getStatus())
                .isEqualTo(TopUpPurchaseStatus.REFUNDED);
        assertThat(eventRepository.countByUserIdAndEventType(failed.getUserId(), CreditEventType.PURCHASE_REFUND))
                .isEqualTo(2L);

        TopUpPurchase unknown = paidPurchase("refund-unknown");
        paymentAdapter.setRefundOutcome(unknown.getPaymentReference(), RefundOutcome.UNKNOWN);
        CreditEvent held = purchaseService.requestRefund(unknown.getPurchaseId(), unknown.getPaymentReference());
        assertThat(held.getStatus()).isEqualTo(CreditEventStatus.RESERVED);
        TopUpPurchase review = purchaseRepository.findById(unknown.getPurchaseId()).orElseThrow();
        assertThat(review.getStatus()).isEqualTo(TopUpPurchaseStatus.REVIEW_REQUIRED);
        UUID attemptId = review.getRefundAttemptId();
        assertThat(bucketRepository.findByGrantKey("topup:v1:" + unknown.getPurchaseId()).orElseThrow())
                .satisfies(bucket -> {
                    assertThat(bucket.getAvailableAmount()).isZero();
                    assertThat(bucket.getRefundHeldAmount()).isEqualTo(7_000L);
                });
        assertThat(walletRepository.findById(unknown.getUserId()).orElseThrow().getBalance()).isEqualTo(1_000L);

        paymentAdapter.setRefundOutcome(unknown.getPaymentReference(), RefundOutcome.SUCCEEDED);
        CreditEvent completed = purchaseService.requestRefund(unknown.getPurchaseId(), unknown.getPaymentReference());
        assertThat(completed.getSettlementReason()).isEqualTo(CreditSettlementReason.SUCCESS);
        TopUpPurchase refunded = purchaseRepository.findById(unknown.getPurchaseId()).orElseThrow();
        assertThat(refunded.getStatus()).isEqualTo(TopUpPurchaseStatus.REFUNDED);
        assertThat(refunded.getRefundAttemptId()).isEqualTo(attemptId);
        purchaseService.refund(unknown.getPurchaseId(), unknown.getPaymentReference());
        assertThat(eventRepository.countByUserIdAndEventType(unknown.getUserId(), CreditEventType.PURCHASE_REFUND))
                .isEqualTo(1L);
    }

    @Test
    @Order(12)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void outOfOrderProviderRefund_shouldAvoidGrantAndExposeUsedCreditSplitBrain() {
        UUID createdUser = createUser("refunded-created");
        activationService.activate(createdUser, ProductCode.PRO_MONTHLY);
        TopUpPurchase created = purchaseService.request(createdUser, "created-refund:" + UUID.randomUUID());
        paymentAdapter.markPaid(created.getPaymentReference());
        paymentAdapter.markRefunded(created.getPaymentReference());
        purchaseService.refund(created.getPurchaseId(), created.getPaymentReference());
        assertThat(purchaseRepository.findById(created.getPurchaseId()).orElseThrow().getStatus())
                .isEqualTo(TopUpPurchaseStatus.REFUNDED);
        assertThat(bucketRepository.findByGrantKey("topup:v1:" + created.getPurchaseId())).isEmpty();

        TopUpPurchase used = paidPurchase("refunded-used");
        UUID reference = UUID.randomUUID();
        creditLedgerService.reserve(used.getUserId(), 1_001L, "used-refund:" + reference, reference, "used before provider refund");
        creditLedgerService.commit(reference);
        paymentAdapter.markRefunded(used.getPaymentReference());
        purchaseService.refund(used.getPurchaseId(), used.getPaymentReference());
        purchaseService.refund(used.getPurchaseId(), used.getPaymentReference());
        TopUpPurchase review = purchaseRepository.findById(used.getPurchaseId()).orElseThrow();
        assertThat(review.getStatus()).isEqualTo(TopUpPurchaseStatus.REVIEW_REQUIRED);
        assertThat(review.getReviewReason()).contains("USED_OR_RESERVED");
        assertThat(eventRepository.countByUserIdAndEventType(used.getUserId(), CreditEventType.PURCHASE_REFUND)).isZero();
    }

    @Test
    @Order(13)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void paidCallback_shouldNotGrantAfterRefundedOrExpiredEntitlement() {
        UUID refundedUser = createUser("settle-refunded");
        SubscriptionActivationResult refundedSubscription = activationService.activate(refundedUser, ProductCode.PRO_MONTHLY);
        TopUpPurchase refundedPurchase = purchaseService.request(refundedUser, "settle-refunded:" + UUID.randomUUID());
        paymentAdapter.markPaid(refundedPurchase.getPaymentReference());
        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                subscriptionRepository.findByIdForUpdate(refundedSubscription.subscription().getSubscriptionId())
                        .orElseThrow().markRefunded());
        assertThat(purchaseService.settle(refundedPurchase.getPurchaseId(), refundedPurchase.getPaymentReference())).isEmpty();

        UUID expiredUser = createUser("settle-expired");
        SubscriptionActivationResult expiredSubscription = activationService.activate(expiredUser, ProductCode.PRO_MONTHLY);
        TopUpPurchase expiredPurchase = purchaseService.request(expiredUser, "settle-expired:" + UUID.randomUUID());
        paymentAdapter.markPaid(expiredPurchase.getPaymentReference());
        jdbcTemplate.update("UPDATE subscriptions SET service_start_at = CURRENT_TIMESTAMP - INTERVAL '2 days', service_end_at = CURRENT_TIMESTAMP - INTERVAL '1 second' WHERE subscription_id = ?",
                expiredSubscription.subscription().getSubscriptionId());
        assertThat(purchaseService.settle(expiredPurchase.getPurchaseId(), expiredPurchase.getPaymentReference())).isEmpty();

        for (TopUpPurchase purchase : List.of(refundedPurchase, expiredPurchase)) {
            assertThat(purchaseRepository.findById(purchase.getPurchaseId()).orElseThrow().getStatus())
                    .isEqualTo(TopUpPurchaseStatus.REVIEW_REQUIRED);
            assertThat(bucketRepository.findByGrantKey("topup:v1:" + purchase.getPurchaseId())).isEmpty();
            assertThat(eventRepository.findByIdempotencyKey("topup:v1:" + purchase.getPurchaseId())).isEmpty();
        }
    }

    @Test
    @Order(14)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void authoritativeRefundedCallback_shouldFinalizeHeldReviewOrCloseNoGrantReview() {
        TopUpPurchase held = paidPurchase("finalize-review");
        transactionService.prepareRefund(held.getPurchaseId(), held.getPaymentReference(), LocalDateTime.now());
        transactionService.markRefundReviewRequired(
                held.getPurchaseId(), held.getPaymentReference(), "PROVIDER_REFUNDED_DB_FINALIZE_FAILED");
        paymentAdapter.markRefunded(held.getPaymentReference());
        purchaseService.refund(held.getPurchaseId(), held.getPaymentReference());
        assertThat(purchaseRepository.findById(held.getPurchaseId()).orElseThrow().getStatus())
                .isEqualTo(TopUpPurchaseStatus.REFUNDED);
        assertThat(bucketRepository.findByGrantKey("topup:v1:" + held.getPurchaseId()).orElseThrow())
                .satisfies(bucket -> {
                    assertThat(bucket.getAvailableAmount()).isZero();
                    assertThat(bucket.getRefundHeldAmount()).isZero();
                });

        UUID noGrantUser = createUser("no-grant-review");
        SubscriptionActivationResult active = activationService.activate(noGrantUser, ProductCode.PRO_MONTHLY);
        TopUpPurchase noGrant = purchaseService.request(noGrantUser, "no-grant-review:" + UUID.randomUUID());
        paymentAdapter.markPaid(noGrant.getPaymentReference());
        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                subscriptionRepository.findByIdForUpdate(active.subscription().getSubscriptionId()).orElseThrow().end());
        assertThat(purchaseService.settle(noGrant.getPurchaseId(), noGrant.getPaymentReference())).isEmpty();
        paymentAdapter.markRefunded(noGrant.getPaymentReference());
        purchaseService.refund(noGrant.getPurchaseId(), noGrant.getPaymentReference());
        assertThat(purchaseRepository.findById(noGrant.getPurchaseId()).orElseThrow().getStatus())
                .isEqualTo(TopUpPurchaseStatus.REFUNDED);
        assertThat(bucketRepository.findByGrantKey("topup:v1:" + noGrant.getPurchaseId())).isEmpty();
    }

    @Test
    @Order(15)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void providerPaidAfterLocalFailure_shouldPersistIdempotentReviewWithoutLedgerMutation() {
        UUID userId = createUser("paid-after-failed");
        activationService.activate(userId, ProductCode.PRO_MONTHLY);
        TopUpPurchase failed = purchaseService.request(userId, "paid-after-failed:" + UUID.randomUUID());
        paymentAdapter.markFailed(failed.getPaymentReference());
        purchaseService.fail(failed.getPurchaseId(), failed.getPaymentReference());
        Optional<Long> balanceBefore = walletRepository.findById(userId).map(wallet -> wallet.getBalance());
        long bucketsBefore = bucketRepository.countByUserId(userId);
        long grantsBefore = eventRepository.countByUserIdAndEventType(userId, CreditEventType.GRANT);
        PaymentSnapshot providerPaid = new PaymentSnapshot(PaymentStatus.PAID, 9_900L, "KRW");

        assertThat(transactionService.settle(
                failed.getPurchaseId(), failed.getPaymentReference(), providerPaid, LocalDateTime.now())).isEmpty();
        TopUpPurchase firstReview = purchaseRepository.findById(failed.getPurchaseId()).orElseThrow();
        assertThat(firstReview.getStatus()).isEqualTo(TopUpPurchaseStatus.REVIEW_REQUIRED);
        assertThat(firstReview.getReviewReason()).isEqualTo("PROVIDER_PAID_FROM_FAILED");
        assertThat(firstReview.getPaidAt()).isNotNull();

        assertThat(transactionService.settle(
                failed.getPurchaseId(), failed.getPaymentReference(), providerPaid, LocalDateTime.now().plusMinutes(1))).isEmpty();
        TopUpPurchase duplicateReview = purchaseRepository.findById(failed.getPurchaseId()).orElseThrow();
        assertThat(duplicateReview.getStatus()).isEqualTo(TopUpPurchaseStatus.REVIEW_REQUIRED);
        assertThat(duplicateReview.getReviewReason()).isEqualTo("PROVIDER_PAID_FROM_FAILED");
        assertThat(duplicateReview.getPaidAt()).isEqualTo(firstReview.getPaidAt());
        assertThat(walletRepository.findById(userId).map(wallet -> wallet.getBalance())).isEqualTo(balanceBefore);
        assertThat(bucketRepository.countByUserId(userId)).isEqualTo(bucketsBefore);
        assertThat(eventRepository.countByUserIdAndEventType(userId, CreditEventType.GRANT)).isEqualTo(grantsBefore);
        assertThat(eventRepository.findByIdempotencyKey("topup:v1:" + failed.getPurchaseId())).isEmpty();
    }

    @Test
    @Order(16)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void providerPaidConflict_shouldPreserveRefundPendingHoldAndRefundedTerminal() {
        PaymentSnapshot providerPaid = new PaymentSnapshot(PaymentStatus.PAID, 9_900L, "KRW");
        TopUpPurchase pending = paidPurchase("paid-refund-pending");
        TopUpRefundPreparation preparation = transactionService.prepareRefund(
                pending.getPurchaseId(), pending.getPaymentReference(), LocalDateTime.now());
        UUID attemptId = preparation.attemptId();
        long pendingRefundEvents = eventRepository.countByUserIdAndEventType(
                pending.getUserId(), CreditEventType.PURCHASE_REFUND);

        assertThat(transactionService.settle(
                pending.getPurchaseId(), pending.getPaymentReference(), providerPaid, LocalDateTime.now())).isEmpty();
        TopUpPurchase pendingConflict = purchaseRepository.findById(pending.getPurchaseId()).orElseThrow();
        assertThat(pendingConflict.getStatus()).isEqualTo(TopUpPurchaseStatus.REFUND_PENDING);
        assertThat(pendingConflict.getRefundAttemptId()).isEqualTo(attemptId);
        assertThat(pendingConflict.getReviewReason()).isEqualTo("PROVIDER_PAID_FROM_REFUND_PENDING");
        assertThat(bucketRepository.findByGrantKey("topup:v1:" + pending.getPurchaseId()).orElseThrow())
                .satisfies(bucket -> {
                    assertThat(bucket.getAvailableAmount()).isZero();
                    assertThat(bucket.getRefundHeldAmount()).isEqualTo(7_000L);
                });
        assertThat(eventRepository.countByUserIdAndEventType(pending.getUserId(), CreditEventType.PURCHASE_REFUND))
                .isEqualTo(pendingRefundEvents);

        TopUpPurchase refunded = paidPurchase("paid-refunded-terminal");
        paymentAdapter.setRefundOutcome(refunded.getPaymentReference(), RefundOutcome.SUCCEEDED);
        purchaseService.requestRefund(refunded.getPurchaseId(), refunded.getPaymentReference());
        long refundedEvents = eventRepository.countByUserIdAndEventType(
                refunded.getUserId(), CreditEventType.PURCHASE_REFUND);
        assertThat(transactionService.settle(
                refunded.getPurchaseId(), refunded.getPaymentReference(), providerPaid, LocalDateTime.now())).isEmpty();
        TopUpPurchase refundedConflict = purchaseRepository.findById(refunded.getPurchaseId()).orElseThrow();
        assertThat(refundedConflict.getStatus()).isEqualTo(TopUpPurchaseStatus.REFUNDED);
        assertThat(refundedConflict.getReviewReason()).isEqualTo("PROVIDER_PAID_FROM_REFUNDED");
        assertThat(bucketRepository.findByGrantKey("topup:v1:" + refunded.getPurchaseId()).orElseThrow())
                .satisfies(bucket -> {
                    assertThat(bucket.getAvailableAmount()).isZero();
                    assertThat(bucket.getRefundHeldAmount()).isZero();
                });
        assertThat(eventRepository.countByUserIdAndEventType(refunded.getUserId(), CreditEventType.PURCHASE_REFUND))
                .isEqualTo(refundedEvents);
    }

    @Test
    @Order(17)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void staleRefundAttemptCannotCompensateCurrentUnknownHold() {
        TopUpPurchase purchase = paidPurchase("stale-refund-attempt");
        LocalDateTime requestedAt = LocalDateTime.now();
        TopUpRefundPreparation preparation = transactionService.prepareRefund(
                purchase.getPurchaseId(), purchase.getPaymentReference(), requestedAt);
        UUID currentAttempt = preparation.attemptId();
        transactionService.recordRefundProviderStatus(purchase.getPurchaseId(), purchase.getPaymentReference(),
                currentAttempt, TopUpRefundProviderStatus.UNKNOWN, "provider timeout");

        assertThatThrownBy(() -> transactionService.compensateRefund(
                purchase.getPurchaseId(), purchase.getPaymentReference(), UUID.randomUUID(), requestedAt.plusSeconds(1)))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode())
                .isEqualTo(ErrorCode.PAYMENT_STATE_CONFLICT);
        assertThat(bucketRepository.findByGrantKey("topup:v1:" + purchase.getPurchaseId()).orElseThrow())
                .satisfies(bucket -> {
                    assertThat(bucket.getAvailableAmount()).isZero();
                    assertThat(bucket.getRefundHeldAmount()).isEqualTo(7_000L);
                });
        assertThat(purchaseRepository.findById(purchase.getPurchaseId()).orElseThrow().getStatus())
                .isEqualTo(TopUpPurchaseStatus.REVIEW_REQUIRED);
    }

    @Test
    @Order(18)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void currentUnknownRefundAttemptCannotBeCompensated() {
        TopUpPurchase purchase = paidPurchase("unknown-refund-attempt");
        LocalDateTime requestedAt = LocalDateTime.now();
        TopUpRefundPreparation preparation = transactionService.prepareRefund(
                purchase.getPurchaseId(), purchase.getPaymentReference(), requestedAt);
        UUID currentAttempt = preparation.attemptId();
        transactionService.recordRefundProviderStatus(purchase.getPurchaseId(), purchase.getPaymentReference(),
                currentAttempt, TopUpRefundProviderStatus.UNKNOWN, "provider timeout");

        assertThatThrownBy(() -> transactionService.compensateRefund(
                purchase.getPurchaseId(), purchase.getPaymentReference(), currentAttempt, requestedAt.plusSeconds(1)))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode())
                .isEqualTo(ErrorCode.PAYMENT_STATE_CONFLICT);
        assertThat(bucketRepository.findByGrantKey("topup:v1:" + purchase.getPurchaseId()).orElseThrow())
                .satisfies(bucket -> {
                    assertThat(bucket.getAvailableAmount()).isZero();
                    assertThat(bucket.getRefundHeldAmount()).isEqualTo(7_000L);
                });
    }

    @Test
    @Order(19)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void concurrentCancelAndTopUp_shouldRemainEligibleUntilScheduledEndThenBlock() throws Exception {
        UUID userId = createUser("cancel-topup-race");
        SubscriptionActivationResult active = activationService.activate(userId, ProductCode.PRO_MONTHLY);
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<?> cancel = executor.submit(() -> { start.await(); return cancellationService.cancel(userId); });
            Future<?> topUp = executor.submit(() -> { start.await(); return purchaseService.request(
                    userId, "cancel-topup:" + UUID.randomUUID()); });
            start.countDown();
            cancel.get();
            assertThat(topUp.get()).isInstanceOf(TopUpPurchase.class);
        }
        assertThat(subscriptionRepository.findById(active.subscription().getSubscriptionId()).orElseThrow().getStatus())
                .isEqualTo(SubscriptionStatus.CANCEL_SCHEDULED);

        LocalDateTime endedAt = LocalDateTime.now().minusSeconds(1);
        jdbcTemplate.update("UPDATE subscriptions SET service_start_at = ?, service_end_at = ? WHERE subscription_id = ?",
                endedAt.minusDays(1), endedAt, active.subscription().getSubscriptionId());
        assertThat(endingItemService.endIfDue(active.subscription().getSubscriptionId(), LocalDateTime.now())).isTrue();
        assertThatThrownBy(() -> purchaseService.request(userId, "ended-topup:" + UUID.randomUUID()))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode())
                .isEqualTo(ErrorCode.TOP_UP_NOT_ELIGIBLE);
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
        assertThatThrownBy(() -> purchaseService.requestRefund(purchase.getPurchaseId(), purchase.getPaymentReference()))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode())
                .isEqualTo(ErrorCode.TOP_UP_REFUND_NOT_ALLOWED);
        assertThat(purchaseRepository.findById(purchase.getPurchaseId()).orElseThrow().getStatus())
                .isEqualTo(TopUpPurchaseStatus.PAID);
    }

    private void assertTopUpSnapshotRejected(UUID userId, UUID subscriptionId, long priceKrw,
                                              long creditAmount, String policyVersion) {
        assertThatThrownBy(() -> jdbcTemplate.update("""
                INSERT INTO top_up_purchases (purchase_id,user_id,qualifying_subscription_id,status,policy_version,
                    price_krw,credit_amount,idempotency_key,version,created_at,updated_at)
                VALUES (?, ?, ?, 'CREATED', ?, ?, ?, ?, 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """, UUID.randomUUID(), userId, subscriptionId, policyVersion, priceKrw, creditAmount,
                "invalid-snapshot:" + UUID.randomUUID())).isInstanceOf(Exception.class);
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
        @Bean BillingProperties billingProperties() { return new BillingProperties(true, "toss"); }
        @Bean TossPaymentsProperties tossPaymentsProperties() {
            return new TossPaymentsProperties(
                    "test-client-key", "test-secret-key", java.net.URI.create("https://api.toss.test"),
                    java.net.URI.create("https://bukae.test/billing/toss"),
                    "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=", 1);
        }
    }
}
