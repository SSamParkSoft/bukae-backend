package com.java.bukae.user.service.subscription;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.config.JpaConfig;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.billing.BillingPaymentMethod;
import com.java.bukae.user.entity.billing.BillingRenewalAttempt;
import com.java.bukae.user.entity.billing.BillingRenewalAttemptStatus;
import com.java.bukae.user.entity.subscription.*;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.credit.CreditBucketRepository;
import com.java.bukae.user.repository.credit.CreditEventRepository;
import com.java.bukae.user.repository.credit.CreditAllocationRepository;
import com.java.bukae.user.entity.credit.CreditEventType;
import com.java.bukae.user.repository.credit.UserCreditRepository;
import com.java.bukae.user.repository.subscription.SubscriptionPeriodRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.repository.billing.BillingPaymentMethodRepository;
import com.java.bukae.user.repository.billing.BillingRenewalAttemptRepository;
import com.java.bukae.user.service.billing.CreditPolicyCatalogV1;
import com.java.bukae.user.service.credit.BetaCreditGrantService;
import com.java.bukae.user.service.credit.CreditGrantService;
import com.java.bukae.user.service.credit.CreditReservationService;
import com.java.bukae.user.service.credit.CreditLedgerService;
import com.java.bukae.user.service.credit.CreditExpiryService;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.payment.ManualSubscriptionRefundAdapter;
import com.java.bukae.user.service.payment.RefundOutcome;
import com.java.bukae.user.scheduler.SubscriptionCreditScheduler;
import com.java.bukae.user.entity.credit.CreditBucketType;
import com.java.bukae.user.entity.credit.CreditBucket;
import com.java.bukae.user.entity.credit.CreditEvent;
import com.java.bukae.user.repository.credit.CreditHistoryRepository;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.MountableFile;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("postgres")
@DataJpaTest
@ActiveProfiles("test")
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaConfig.class, ApplicationClockConfig.class, CreditPolicyCatalogV1.class,
        BetaCreditGrantService.class, CreditGrantService.class, CreditReservationService.class,
        CreditLedgerService.class, CreditExpiryService.class,
        LocalSubscriptionActivationService.class, SubscriptionPeriodGrantItemService.class,
        SubscriptionPeriodGrantService.class,
        SubscriptionCancellationService.class, SubscriptionEndingItemService.class, SubscriptionEndingService.class,
        SubscriptionRefundPolicy.class, SubscriptionRefundTransactionService.class,
        SubscriptionRefundApplicationService.class, ManualSubscriptionRefundAdapter.class,
        SubscriptionRefundReconciliationItemService.class, SubscriptionRefundReconciliationService.class,
        SubscriptionCreditScheduler.class, AccountLifecycleFence.class})
class SubscriptionPersistencePostgresTest {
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

    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired UserRepository userRepository;
    @Autowired UserCreditRepository userCreditRepository;
    @Autowired CreditBucketRepository creditBucketRepository;
    @Autowired CreditEventRepository creditEventRepository;
    @Autowired CreditAllocationRepository creditAllocationRepository;
    @Autowired CreditHistoryRepository creditHistoryRepository;
    @Autowired BetaCreditGrantService betaCreditGrantService;
    @Autowired SubscriptionRepository subscriptionRepository;
    @Autowired BillingPaymentMethodRepository paymentMethodRepository;
    @Autowired BillingRenewalAttemptRepository renewalAttemptRepository;
    @Autowired SubscriptionPeriodRepository periodRepository;
    @Autowired LocalSubscriptionActivationService activationService;
    @Autowired SubscriptionPeriodGrantService periodGrantService;
    @Autowired SubscriptionPeriodGrantItemService periodGrantItemService;
    @Autowired CreditLedgerService creditLedgerService;
    @Autowired CreditExpiryService creditExpiryService;
    @Autowired SubscriptionCreditScheduler subscriptionCreditScheduler;
    @Autowired SubscriptionCancellationService cancellationService;
    @Autowired SubscriptionEndingItemService endingItemService;
    @Autowired SubscriptionRefundApplicationService refundService;
    @Autowired SubscriptionRefundTransactionService refundTransactionService;
    @Autowired ManualSubscriptionRefundAdapter subscriptionRefundAdapter;
    @Autowired SubscriptionRefundReconciliationService refundReconciliationService;
    @Autowired PlatformTransactionManager transactionManager;

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void phase2bSchema_shouldUpgradeToPhase3aValidateAndPreserveCreditData() throws Exception {
        jdbcTemplate.execute("DROP TABLE IF EXISTS top_up_purchases, subscription_periods, subscriptions, credit_allocations, credit_events, credit_buckets CASCADE");
        Path phase2b = Path.of(System.getProperty("user.dir"), "src", "test", "resources", "db",
                "credit-policy-v1-phase2b.sql");
        assertThat(executePsql(phase2b, "/tmp/credit-policy-v1-phase2b.sql").getExitCode()).isZero();
        ensureRefundHoldSchema();
        ensureReferenceRecoverySchema();

        UUID legacyUserId = createUser("phase2b");
        betaCreditGrantService.ensureGranted(legacyUserId);
        UUID legacyBucketId = creditBucketRepository.findByGrantKey("beta:v1:" + legacyUserId).orElseThrow().getBucketId();
        UUID legacyEventId = creditEventRepository.findByIdempotencyKey("beta:v1:" + legacyUserId).orElseThrow().getEventId();
        long legacyBalance = userCreditRepository.findById(legacyUserId).orElseThrow().getBalance();

        Path phase3a = Path.of(System.getProperty("user.dir"), "..", "ops", "database",
                "2026-07-14-credit-policy-v1-phase3a-subscriptions.sql").normalize();
        org.testcontainers.containers.Container.ExecResult upgraded = executePsql(
                phase3a, "/tmp/credit-policy-v1-phase3a-subscriptions.sql");
        assertThat(upgraded.getExitCode()).withFailMessage(upgraded.getStderr()).isZero();
        Path phase3c = Path.of(System.getProperty("user.dir"), "..", "ops", "database",
                "2026-07-14-credit-policy-v1-phase3c-top-up.sql").normalize();
        var phase3cResult = executePsql(phase3c, "/tmp/credit-policy-v1-phase3c-top-up.sql");
        assertThat(phase3cResult.getExitCode()).withFailMessage(phase3cResult.getStderr()).isZero();
        Path sagaFix = Path.of(System.getProperty("user.dir"), "..", "ops", "database",
                "2026-07-14-credit-policy-v1-phase3c-refund-saga-fix.sql").normalize();
        var sagaFixResult = executePsql(sagaFix, "/tmp/credit-policy-v1-phase3c-refund-saga-fix.sql");
        assertThat(sagaFixResult.getExitCode()).withFailMessage(sagaFixResult.getStderr()).isZero();
        UUID legacySubscriptionId = UUID.randomUUID();
        UUID legacyPeriodId = UUID.randomUUID();
        LocalDateTime legacyStart = LocalDateTime.now().minusDays(1).truncatedTo(ChronoUnit.MICROS);
        jdbcTemplate.update("""
                INSERT INTO subscriptions (subscription_id,user_id,product_code,status,service_start_at,service_end_at,
                    total_price_krw,monthly_credits,term_months,period_count,refund_per_period_krw,policy_version,
                    version,created_at,updated_at)
                VALUES (?,?, 'PRO_SIX_MONTH','ACTIVE',?,?,41400,7000,6,6,6900,'v1',0,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)
                """, legacySubscriptionId, legacyUserId, legacyStart, legacyStart.plusMonths(6));
        jdbcTemplate.update("""
                INSERT INTO subscription_periods (subscription_period_id,subscription_id,user_id,period_index,
                    period_start_at,period_end_at,status,credit_amount,refund_amount_krw,version,created_at,updated_at)
                VALUES (?,?,?,1,?,?,'GRANTED',7000,6900,0,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)
                """, legacyPeriodId, legacySubscriptionId, legacyUserId, legacyStart, legacyStart.plusMonths(1));
        Path phase3d = Path.of(System.getProperty("user.dir"), "..", "ops", "database",
                "2026-07-14-credit-policy-v1-phase3d-subscription-lifecycle.sql").normalize();
        var phase3dResult = executePsql(phase3d, "/tmp/credit-policy-v1-phase3d-subscription-lifecycle.sql");
        assertThat(phase3dResult.getExitCode()).withFailMessage(phase3dResult.getStderr()).isZero();
        Path renewalSnapshot = Path.of(System.getProperty("user.dir"), "..", "ops", "database",
                "2026-08-24-renewal-snapshot-and-credit-spendability.sql").normalize();
        var renewalSnapshotResult = executePsql(
                renewalSnapshot, "/tmp/renewal-snapshot-and-credit-spendability.sql");
        assertThat(renewalSnapshotResult.getExitCode()).withFailMessage(renewalSnapshotResult.getStderr()).isZero();

        assertThat(userCreditRepository.findById(legacyUserId).orElseThrow().getBalance()).isEqualTo(legacyBalance);
        assertThat(creditBucketRepository.findById(legacyBucketId)).isPresent();
        assertThat(creditEventRepository.findById(legacyEventId)).isPresent();
        assertThat(creditEventRepository.countByUserIdAndEventType(legacyUserId, CreditEventType.GRANT)).isEqualTo(1L);
        assertThat(creditAllocationRepository.countByUserId(legacyUserId)).isEqualTo(1L);
        assertThat(subscriptionRepository.findById(legacySubscriptionId)).isPresent()
                .get().extracting(Subscription::getStatus).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(periodRepository.findById(legacyPeriodId)).isPresent().get().satisfies(period -> {
            assertThat(period.getStatus()).isEqualTo(SubscriptionPeriodStatus.GRANTED);
            assertThat(period.getGrantedAt()).isEqualTo(legacyStart);
        });
        validatePhase3aSchema();

        UUID subscriberId = createUser("subscriber");
        SubscriptionActivationResult result = activationService.activate(subscriberId, ProductCode.PRO_SIX_MONTH);
        assertThat(subscriptionRepository.findById(result.subscription().getSubscriptionId())).isPresent();
        assertThat(periodRepository.findBySubscriptionIdOrderByPeriodIndex(result.subscription().getSubscriptionId()))
                .hasSize(6)
                .allSatisfy(period -> assertThat(period.getStatus()).isEqualTo(SubscriptionPeriodStatus.SCHEDULED));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void database_shouldRejectSecondActiveSubscriptionAndDuplicatePeriodIndex() throws Exception {
        Path phase3a = Path.of(System.getProperty("user.dir"), "..", "ops", "database",
                "2026-07-14-credit-policy-v1-phase3a-subscriptions.sql").normalize();
        assertThat(executePsql(phase3a, "/tmp/credit-policy-v1-phase3a-constraints.sql").getExitCode()).isZero();
        Path phase3d = Path.of(System.getProperty("user.dir"), "..", "ops", "database",
                "2026-07-14-credit-policy-v1-phase3d-subscription-lifecycle.sql").normalize();
        assertThat(executePsql(phase3d, "/tmp/credit-policy-v1-phase3d-constraints.sql").getExitCode()).isZero();
        UUID userId = createUser("unique");
        SubscriptionActivationResult active = activationService.activate(userId, ProductCode.PRO_MONTHLY);
        Subscription original = active.subscription();

        Subscription duplicate = Subscription.builder()
                .subscriptionId(UUID.randomUUID()).userId(userId).productCode(ProductCode.PRO_MONTHLY)
                .status(SubscriptionStatus.CANCEL_SCHEDULED)
                .serviceStartAt(original.getServiceStartAt()).serviceEndAt(original.getServiceEndAt())
                .totalPriceKrw(15_900L).monthlyCredits(7_000L).termMonths(1).periodCount(1)
                .refundPerPeriodKrw(15_900L).policyVersion("v1").build();
        assertThatThrownBy(() -> subscriptionRepository.saveAndFlush(duplicate))
                .isInstanceOf(DataIntegrityViolationException.class);

        SubscriptionPeriod first = active.periods().getFirst();
        SubscriptionPeriod duplicatePeriod = SubscriptionPeriod.builder()
                .subscriptionPeriodId(UUID.randomUUID()).subscriptionId(original.getSubscriptionId()).userId(userId)
                .periodIndex(1).periodStartAt(first.getPeriodStartAt()).periodEndAt(first.getPeriodEndAt())
                .status(SubscriptionPeriodStatus.SCHEDULED).creditAmount(7_000L).refundAmountKrw(15_900L).build();
        assertThatThrownBy(() -> periodRepository.saveAndFlush(duplicatePeriod))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void monthlyAndMissedSixMonthPeriods_shouldGrantOnlyDuePeriodsIndividually() {
        UUID monthlyUser = createUser("monthly-due");
        SubscriptionActivationResult monthly = activationService.activate(monthlyUser, ProductCode.PRO_MONTHLY);
        UUID sixMonthUser = createUser("six-missed");
        LocalDateTime now = LocalDateTime.now(ApplicationClockConfig.SEOUL_ZONE);
        Subscription sixMonth = saveSubscriptionWithPeriods(
                sixMonthUser, SubscriptionStatus.ACTIVE, now.minusMonths(3), 6);

        periodGrantService.grantDuePeriods();

        assertThat(periodRepository.findById(monthly.periods().getFirst().getSubscriptionPeriodId()).orElseThrow().getStatus())
                .isEqualTo(SubscriptionPeriodStatus.GRANTED);
        assertThat(creditBucketRepository.findByGrantKey(
                "plan:v1:" + monthly.subscription().getSubscriptionId() + ":1")).isPresent();
        List<SubscriptionPeriod> sixPeriods = periodRepository.findBySubscriptionIdOrderByPeriodIndex(sixMonth.getSubscriptionId());
        assertThat(sixPeriods.subList(0, 4)).allSatisfy(period ->
                assertThat(period.getStatus()).isEqualTo(SubscriptionPeriodStatus.GRANTED));
        assertThat(sixPeriods.subList(4, 6)).allSatisfy(period ->
                assertThat(period.getStatus()).isEqualTo(SubscriptionPeriodStatus.SCHEDULED));
        assertThat(creditBucketRepository.findByUserId(sixMonthUser).stream()
                .filter(bucket -> bucket.getBucketType() == CreditBucketType.PRO_PLAN)).hasSize(4);
        assertThat(userCreditRepository.findById(sixMonthUser).orElseThrow().getBalance()).isEqualTo(29_000L);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void concurrentSchedulers_shouldGrantOneBucketAndOneEvent() throws Exception {
        UUID userId = createUser("concurrent-due");
        SubscriptionActivationResult activation = activationService.activate(userId, ProductCode.PRO_MONTHLY);
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<Integer> first = executor.submit(() -> { start.await(); return periodGrantService.grantDuePeriods(); });
            Future<Integer> second = executor.submit(() -> { start.await(); return periodGrantService.grantDuePeriods(); });
            start.countDown();
            first.get();
            second.get();
        }

        String grantKey = "plan:v1:" + activation.subscription().getSubscriptionId() + ":1";
        assertThat(creditBucketRepository.findByGrantKey(grantKey)).isPresent();
        assertThat(creditEventRepository.findByIdempotencyKey(grantKey)).isPresent();
        assertThat(creditBucketRepository.findByUserId(userId).stream()
                .filter(bucket -> bucket.getBucketType() == CreditBucketType.PRO_PLAN)).hasSize(1);
        assertThat(userCreditRepository.findById(userId).orElseThrow().getBalance()).isEqualTo(8_000L);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void poisonPeriod_shouldRollbackAloneAndHealthyPeriodShouldStillGrant() {
        LocalDateTime now = LocalDateTime.now(ApplicationClockConfig.SEOUL_ZONE);
        UUID poisonUser = createUser("poison-period");
        jdbcTemplate.update("""
                INSERT INTO user_credits (user_id, balance, version, created_at, updated_at)
                VALUES (?, 0, 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """, poisonUser);
        Subscription poison = saveSubscriptionWithPeriods(
                poisonUser, SubscriptionStatus.ACTIVE, now.minusDays(2), 1);
        UUID healthyUser = createUser("healthy-period");
        Subscription healthy = saveSubscriptionWithPeriods(
                healthyUser, SubscriptionStatus.ACTIVE, now.minusDays(1), 1);

        assertThat(periodGrantService.grantDuePeriods()).isGreaterThanOrEqualTo(1);

        assertThat(periodRepository.findBySubscriptionIdOrderByPeriodIndex(poison.getSubscriptionId()).getFirst().getStatus())
                .isEqualTo(SubscriptionPeriodStatus.SCHEDULED);
        assertThat(creditBucketRepository.findByUserId(poisonUser)).isEmpty();
        assertThat(periodRepository.findBySubscriptionIdOrderByPeriodIndex(healthy.getSubscriptionId()).getFirst().getStatus())
                .isEqualTo(SubscriptionPeriodStatus.GRANTED);
        assertThat(creditBucketRepository.findByUserId(healthyUser).stream()
                .filter(bucket -> bucket.getBucketType() == CreditBucketType.PRO_PLAN)).hasSize(1);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void refundAndGrantRace_shouldFollowSubscriptionThenPeriodTerminalOrder() throws Exception {
        LocalDateTime now = LocalDateTime.now(ApplicationClockConfig.SEOUL_ZONE);
        UUID refundFirstUser = createUser("refund-first");
        SubscriptionActivationResult refundFirst = activationService.activate(refundFirstUser, ProductCode.PRO_MONTHLY);
        SubscriptionPeriod refundFirstPeriod = refundFirst.periods().getFirst();
        LocalDateTime grantAt = now.plusMinutes(1);
        CountDownLatch subscriptionLocked = new CountDownLatch(1);
        CountDownLatch grantStarted = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<?> refund = executor.submit(() -> {
                new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                    Subscription subscription = subscriptionRepository
                            .findByIdForUpdate(refundFirst.subscription().getSubscriptionId()).orElseThrow();
                    subscriptionLocked.countDown();
                    try { grantStarted.await(); } catch (InterruptedException exception) { throw new RuntimeException(exception); }
                    SubscriptionPeriod period = periodRepository
                            .findByIdForUpdateSkipLocked(refundFirstPeriod.getSubscriptionPeriodId()).orElseThrow();
                    subscription.markRefunded();
                    period.markRefunded();
                });
                return null;
            });
            subscriptionLocked.await();
            Future<Boolean> grant = executor.submit(() -> {
                grantStarted.countDown();
                return periodGrantItemService.grantIfDue(refundFirstPeriod.getSubscriptionPeriodId(), grantAt);
            });
            refund.get();
            assertThat(grant.get()).isFalse();
        }
        assertThat(creditBucketRepository.findByUserId(refundFirstUser)).isEmpty();
        assertThat(periodRepository.findById(refundFirstPeriod.getSubscriptionPeriodId()).orElseThrow().getStatus())
                .isEqualTo(SubscriptionPeriodStatus.REFUNDED);

        UUID grantFirstUser = createUser("grant-first");
        SubscriptionActivationResult grantFirst = activationService.activate(grantFirstUser, ProductCode.PRO_MONTHLY);
        SubscriptionPeriod grantFirstPeriod = grantFirst.periods().getFirst();
        assertThat(periodGrantItemService.grantIfDue(grantFirstPeriod.getSubscriptionPeriodId(), grantAt)).isTrue();
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            Subscription subscription = subscriptionRepository
                    .findByIdForUpdate(grantFirst.subscription().getSubscriptionId()).orElseThrow();
            SubscriptionPeriod period = periodRepository
                    .findByIdForUpdateSkipLocked(grantFirstPeriod.getSubscriptionPeriodId()).orElseThrow();
            subscription.markRefunded();
            period.markRefunded();
        });
        assertThat(creditBucketRepository.findByGrantKey(
                "plan:v1:" + grantFirst.subscription().getSubscriptionId() + ":1")).isPresent();
        assertThat(periodRepository.findById(grantFirstPeriod.getSubscriptionPeriodId()).orElseThrow().getStatus())
                .isEqualTo(SubscriptionPeriodStatus.REFUNDED);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void scheduler_shouldBackfillEarnedEndedPeriodsButRejectRefundedStates() {
        LocalDateTime now = LocalDateTime.now(ApplicationClockConfig.SEOUL_ZONE);
        UUID cancelUser = createUser("cancel-scheduled");
        Subscription cancelScheduled = saveSubscriptionWithPeriods(
                cancelUser, SubscriptionStatus.CANCEL_SCHEDULED, now.minusDays(1), 1);
        UUID endedUser = createUser("ended");
        Subscription ended = saveSubscriptionWithPeriods(endedUser, SubscriptionStatus.ENDED, now.minusDays(1), 1);
        UUID refundedUser = createUser("refunded");
        Subscription refunded = saveSubscriptionWithPeriods(refundedUser, SubscriptionStatus.REFUNDED, now.minusDays(1), 1);
        UUID refundedPeriodUser = createUser("refunded-period");
        Subscription activeWithRefundedPeriod = saveSubscriptionWithPeriods(
                refundedPeriodUser, SubscriptionStatus.ACTIVE, now.minusDays(1), 1);
        SubscriptionPeriod refundedPeriod = periodRepository
                .findBySubscriptionIdOrderByPeriodIndex(activeWithRefundedPeriod.getSubscriptionId()).getFirst();
        refundedPeriod.markRefunded();
        periodRepository.saveAndFlush(refundedPeriod);
        UUID expiredEntitlementUser = createUser("expired-entitlement");
        Subscription expiredEntitlement = saveSubscriptionWithPeriods(
                expiredEntitlementUser, SubscriptionStatus.ACTIVE, now.minusMonths(2), 1);

        periodGrantService.grantDuePeriods();

        assertThat(periodRepository.findBySubscriptionIdOrderByPeriodIndex(cancelScheduled.getSubscriptionId()).getFirst().getStatus())
                .isEqualTo(SubscriptionPeriodStatus.GRANTED);
        assertThat(periodRepository.findBySubscriptionIdOrderByPeriodIndex(ended.getSubscriptionId()).getFirst().getStatus())
                .isEqualTo(SubscriptionPeriodStatus.GRANTED);
        assertThat(periodRepository.findBySubscriptionIdOrderByPeriodIndex(refunded.getSubscriptionId()).getFirst().getStatus())
                .isEqualTo(SubscriptionPeriodStatus.SCHEDULED);
        assertThat(periodRepository.findById(refundedPeriod.getSubscriptionPeriodId()).orElseThrow().getStatus())
                .isEqualTo(SubscriptionPeriodStatus.REFUNDED);
        assertThat(creditBucketRepository.findByUserId(refundedPeriodUser).stream()
                .noneMatch(bucket -> bucket.getBucketType() == CreditBucketType.PRO_PLAN)).isTrue();
        assertThat(periodRepository.findBySubscriptionIdOrderByPeriodIndex(expiredEntitlement.getSubscriptionId())
                .getFirst().getStatus()).isEqualTo(SubscriptionPeriodStatus.GRANTED);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void planExpiry_shouldRemoveOnlyAvailableThenExpireSystemReleaseWithoutExtendingExpiry() {
        UUID userId = createUser("expiry");
        SubscriptionActivationResult activation = activationService.activate(userId, ProductCode.PRO_MONTHLY);
        SubscriptionPeriod grantPeriod = periodRepository.findById(
                activation.periods().getFirst().getSubscriptionPeriodId()).orElseThrow();
        LocalDateTime grantedAt = LocalDateTime.now(ApplicationClockConfig.SEOUL_ZONE).minusMonths(3).plusDays(1);
        creditLedgerService.grantPlan(userId, activation.subscription().getSubscriptionId(), 1,
                grantPeriod.getSubscriptionPeriodId(), 7_000L, grantPeriod.getPeriodEndAt(), grantedAt);
        String grantKey = "plan:v1:" + activation.subscription().getSubscriptionId() + ":1";
        com.java.bukae.user.entity.credit.CreditBucket plan = creditBucketRepository.findByGrantKey(grantKey).orElseThrow();
        assertThat(plan.getExpiresAt()).isEqualTo(grantPeriod.getPeriodEndAt());

        UUID betaReference = UUID.randomUUID();
        creditLedgerService.reserve(userId, 1_000L, "beta-first:" + betaReference, betaReference, "consume beta first");
        creditLedgerService.commit(betaReference);
        UUID reservationId = UUID.randomUUID();
        creditLedgerService.reserve(userId, 1_000L, "reservation:" + reservationId, reservationId, "expiry race");
        LocalDateTime firstExpiry = LocalDateTime.now(ApplicationClockConfig.SEOUL_ZONE).minusSeconds(1)
                .truncatedTo(ChronoUnit.MICROS);
        com.java.bukae.user.entity.credit.CreditBucket reservedPlan =
                creditBucketRepository.findById(plan.getBucketId()).orElseThrow();
        org.springframework.test.util.ReflectionTestUtils.setField(reservedPlan, "expiresAt", firstExpiry);
        creditBucketRepository.saveAndFlush(reservedPlan);
        assertThat(expiredCandidateIds(firstExpiry)).contains(plan.getBucketId());
        creditExpiryService.expireAvailable(plan.getBucketId(), firstExpiry);
        creditExpiryService.expireAvailable(plan.getBucketId(), firstExpiry);

        com.java.bukae.user.entity.credit.CreditBucket afterExpiry = creditBucketRepository.findById(plan.getBucketId()).orElseThrow();
        assertThat(afterExpiry.getAvailableAmount()).isZero();
        assertThat(afterExpiry.getReservedAmount()).isEqualTo(1_000L);
        assertThat(expiredCandidateIds(firstExpiry)).doesNotContain(plan.getBucketId());
        assertThat(userCreditRepository.findById(userId).orElseThrow().getBalance()).isZero();
        assertThat(creditEventRepository.countByUserIdAndEventType(userId, CreditEventType.EXPIRY)).isEqualTo(1L);

        creditLedgerService.releaseSystemFailure(reservationId);
        com.java.bukae.user.entity.credit.CreditBucket released = creditBucketRepository.findById(plan.getBucketId()).orElseThrow();
        assertThat(released.getAvailableAmount()).isEqualTo(1_000L);
        assertThat(released.getReservedAmount()).isZero();
        assertThat(released.getExpiresAt()).isEqualTo(firstExpiry);
        assertThat(expiredCandidateIds(firstExpiry)).contains(plan.getBucketId());
        creditExpiryService.expireAvailable(plan.getBucketId(), firstExpiry);

        assertThat(creditEventRepository.countByUserIdAndEventType(userId, CreditEventType.EXPIRY)).isEqualTo(2L);
        assertThat(userCreditRepository.findById(userId).orElseThrow().getBalance()).isZero();
        long available = creditBucketRepository.findByUserId(userId).stream()
                .mapToLong(com.java.bukae.user.entity.credit.CreditBucket::getAvailableAmount).sum();
        assertThat(available).isZero();
        assertThat(creditAllocationRepository.countByUserId(userId)).isEqualTo(6L);
        assertThat(creditHistoryRepository.countByUserId(userId)).isEqualTo(7L);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void delayedPlanGrant_shouldKeepAuthoritativeMonthEndPeriodExpiry() {
        UUID userId = createUser("delayed-month-end");
        UUID subscriptionId = UUID.randomUUID();
        UUID periodId = UUID.randomUUID();
        LocalDateTime grantedAt = LocalDateTime.of(2028, 2, 29, 14, 0);
        LocalDateTime periodEndAt = LocalDateTime.of(2028, 3, 31, 14, 0);

        creditLedgerService.grantPlan(userId, subscriptionId, 1, periodId, 7_000L, periodEndAt, grantedAt);

        CreditBucket bucket = creditBucketRepository
                .findByGrantKey("plan:v1:" + subscriptionId + ":1").orElseThrow();
        assertThat(bucket.getGrantedAt()).isEqualTo(grantedAt);
        assertThat(bucket.getExpiresAt()).isEqualTo(periodEndAt);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void alreadyEndedDelayedGrant_shouldRemainExpiredAndCanBeSettled() {
        UUID userId = createUser("late-expired-grant");
        UUID subscriptionId = UUID.randomUUID();
        UUID periodId = UUID.randomUUID();
        LocalDateTime periodEndAt = LocalDateTime.now(ApplicationClockConfig.SEOUL_ZONE).minusDays(1);
        LocalDateTime grantedAt = periodEndAt.plusHours(3);

        creditLedgerService.grantPlan(userId, subscriptionId, 1, periodId, 7_000L, periodEndAt, grantedAt);
        CreditBucket bucket = creditBucketRepository
                .findByGrantKey("plan:v1:" + subscriptionId + ":1").orElseThrow();

        assertThat(creditBucketRepository.findAvailableForUpdate(userId, grantedAt)).doesNotContain(bucket);
        assertThat(creditExpiryService.expireAvailable(bucket.getBucketId(), grantedAt)).isPresent();
        assertThat(creditBucketRepository.findById(bucket.getBucketId()).orElseThrow().getAvailableAmount()).isZero();
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void topUpGrant_shouldExpireOneCalendarMonthAfterRecordedPaymentDateIncludingLeapDay() {
        UUID userId = createUser("topup-leap-day");
        UUID purchaseId = UUID.randomUUID();
        LocalDateTime grantedAt = LocalDateTime.of(2028, 1, 31, 9, 30);

        creditLedgerService.grantTopUp(userId, purchaseId, 7_000L, grantedAt);

        CreditBucket bucket = creditBucketRepository
                .findByGrantKey("topup:v1:" + purchaseId).orElseThrow();
        assertThat(bucket.getExpiresAt()).isEqualTo(LocalDateTime.of(2028, 2, 29, 9, 30));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void expiryScheduler_shouldExpireTopUpButLeaveBetaUnchanged() {
        UUID userId = createUser("topup-expiry-scheduler");
        betaCreditGrantService.ensureGranted(userId);
        UUID purchaseId = UUID.randomUUID();
        LocalDateTime grantedAt = LocalDateTime.now(ApplicationClockConfig.SEOUL_ZONE).minusMonths(2)
                .truncatedTo(ChronoUnit.MICROS);
        creditLedgerService.grantTopUp(userId, purchaseId, 7_000L, grantedAt);

        subscriptionCreditScheduler.expirePlanCredits();

        CreditBucket beta = creditBucketRepository.findByGrantKey("beta:v1:" + userId).orElseThrow();
        CreditBucket topUp = creditBucketRepository.findByGrantKey("topup:v1:" + purchaseId).orElseThrow();
        assertThat(beta.getExpiresAt()).isNull();
        assertThat(beta.getAvailableAmount()).isEqualTo(1_000L);
        assertThat(topUp.getExpiresAt()).isEqualTo(grantedAt.plusMonths(1));
        assertThat(topUp.getAvailableAmount()).isZero();
        assertThat(creditEventRepository.countByUserIdAndEventType(userId, CreditEventType.EXPIRY)).isEqualTo(1L);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void reservationSettlement_shouldNeverMutatePeriodAndIgnoreFullRelease() {
        UUID committedUser = createUser("period-used-beta");
        SubscriptionActivationResult committed = activationService.activate(committedUser, ProductCode.PRO_SIX_MONTH);
        UUID reference = UUID.randomUUID();
        creditLedgerService.reserve(committedUser, 100L, "period-used:" + reference, reference, "beta use");
        creditLedgerService.settle(reference, 1L);
        SubscriptionPeriod committedPeriod = periodRepository.findById(
                committed.periods().getFirst().getSubscriptionPeriodId()).orElseThrow();
        assertThat(committedPeriod.getStatus()).isEqualTo(SubscriptionPeriodStatus.SCHEDULED);
        assertThat(committedPeriod.getUsedAt()).isNull();

        UUID releasedUser = createUser("period-full-release");
        SubscriptionActivationResult released = activationService.activate(releasedUser, ProductCode.PRO_SIX_MONTH);
        UUID releasedReference = UUID.randomUUID();
        creditLedgerService.reserve(releasedUser, 100L, "period-release:" + releasedReference,
                releasedReference, "system release");
        creditLedgerService.releaseSystemFailure(releasedReference);
        assertThat(periodRepository.findById(released.periods().getFirst().getSubscriptionPeriodId())
                .orElseThrow().getStatus()).isEqualTo(SubscriptionPeriodStatus.SCHEDULED);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void cancellation_shouldRemainEligibleUntilEndAndAllowNewSubscriptionIdentityAfterEnding() {
        UUID userId = createUser("cancel-lifecycle");
        SubscriptionActivationResult first = activationService.activate(userId, ProductCode.PRO_MONTHLY);
        Subscription cancelled = cancellationService.cancel(userId);
        Subscription duplicate = cancellationService.cancel(userId);
        assertThat(cancelled.getStatus()).isEqualTo(SubscriptionStatus.CANCEL_SCHEDULED);
        assertThat(cancelled.getCancelRequestedAt()).isNotNull();
        assertThat(duplicate.getSubscriptionId()).isEqualTo(cancelled.getSubscriptionId());
        assertThat(endingItemService.endIfDue(cancelled.getSubscriptionId(), cancelled.getServiceEndAt().minusSeconds(1)))
                .isFalse();
        assertThat(endingItemService.endIfDue(cancelled.getSubscriptionId(), cancelled.getServiceEndAt()))
                .isTrue();
        SubscriptionActivationResult second = activationService.activate(userId, ProductCode.PRO_MONTHLY);
        assertThat(second.subscription().getSubscriptionId()).isNotEqualTo(first.subscription().getSubscriptionId());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void concurrentCancellationAndDueGrant_shouldUseSubscriptionThenPeriodOrder() throws Exception {
        UUID userId = createUser("cancel-grant-race");
        SubscriptionActivationResult activation = activationService.activate(userId, ProductCode.PRO_MONTHLY);
        SubscriptionPeriod period = activation.periods().getFirst();
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<?> cancel = executor.submit(() -> { start.await(); return cancellationService.cancel(userId); });
            Future<?> grant = executor.submit(() -> { start.await(); return periodGrantItemService.grantIfDue(
                    period.getSubscriptionPeriodId(), LocalDateTime.now().plusMinutes(1)); });
            start.countDown();
            cancel.get(10, TimeUnit.SECONDS);
            assertThat(grant.get(10, TimeUnit.SECONDS)).isEqualTo(true);
        }
        assertThat(subscriptionRepository.findById(activation.subscription().getSubscriptionId()).orElseThrow().getStatus())
                .isEqualTo(SubscriptionStatus.CANCEL_SCHEDULED);
        assertThat(periodRepository.findById(period.getSubscriptionPeriodId()).orElseThrow().getStatus())
                .isEqualTo(SubscriptionPeriodStatus.GRANTED);

        UUID resumeUserId = createUser("resume-grant-race");
        SubscriptionActivationResult resumeActivation = activationService.activate(resumeUserId, ProductCode.PRO_MONTHLY);
        Subscription scheduled = cancellationService.cancel(resumeUserId);
        SubscriptionPeriod resumePeriod = resumeActivation.periods().getFirst();
        CountDownLatch resumeStart = new CountDownLatch(1);
        try (ExecutorService resumeExecutor = Executors.newFixedThreadPool(2)) {
            Future<?> resume = resumeExecutor.submit(() -> {
                resumeStart.await();
                return cancellationService.resume(resumeUserId, scheduled.getSubscriptionId());
            });
            Future<?> resumeGrant = resumeExecutor.submit(() -> {
                resumeStart.await();
                return periodGrantItemService.grantIfDue(
                        resumePeriod.getSubscriptionPeriodId(), LocalDateTime.now().plusMinutes(1));
            });
            resumeStart.countDown();
            resume.get(10, TimeUnit.SECONDS);
            assertThat(resumeGrant.get(10, TimeUnit.SECONDS)).isEqualTo(true);
        }
        assertThat(subscriptionRepository.findById(scheduled.getSubscriptionId()).orElseThrow().getStatus())
                .isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(periodRepository.findById(resumePeriod.getSubscriptionPeriodId()).orElseThrow().getStatus())
                .isEqualTo(SubscriptionPeriodStatus.GRANTED);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void ownerRefundPrepareAndDueGrantRace_usesAdvisoryFenceWithoutReverseUserLock() throws Exception {
        UUID userId = createUser("refund-grant-race");
        SubscriptionActivationResult activation = activationService.activate(userId, ProductCode.PRO_SIX_MONTH);
        Subscription source = activation.subscription();
        BillingPaymentMethod method = paymentMethodRepository.saveAndFlush(BillingPaymentMethod.builder()
                .paymentMethodId(UUID.randomUUID()).userId(userId).provider("TOSS")
                .customerKey("customer-" + userId).billingKeyCiphertext("v1:encrypted")
                .encryptionKeyVersion(1).status("ACTIVE").active(true)
                .registeredAt(LocalDateTime.now()).build());
        renewalAttemptRepository.saveAndFlush(BillingRenewalAttempt.builder()
                .renewalAttemptId(UUID.randomUUID()).sourceSubscriptionId(source.getSubscriptionId())
                .paymentMethodId(method.getPaymentMethodId()).logicalRenewalKey("race:" + source.getSubscriptionId())
                .attemptNumber(0).providerOrderId("race-order-" + UUID.randomUUID())
                .originalDueAt(source.getServiceEndAt()).status(BillingRenewalAttemptStatus.PENDING).build());
        SubscriptionPeriod period = activation.periods().getFirst();
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<Boolean> refund = executor.submit(() -> {
                start.await();
                try {
                    refundService.requestRefund(userId, source.getSubscriptionId());
                    return false;
                } catch (BusinessException expected) {
                    return true;
                }
            });
            Future<?> grant = executor.submit(() -> {
                start.await();
                return periodGrantItemService.grantIfDue(
                        period.getSubscriptionPeriodId(), LocalDateTime.now().plusMinutes(1));
            });
            start.countDown();
            assertThat(refund.get(10, TimeUnit.SECONDS)).isTrue();
            assertThat(grant.get(10, TimeUnit.SECONDS)).isEqualTo(true);
        }
        assertThat(subscriptionRepository.findById(source.getSubscriptionId()).orElseThrow().getStatus())
                .isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(periodRepository.findById(period.getSubscriptionPeriodId()).orElseThrow().getStatus())
                .isEqualTo(SubscriptionPeriodStatus.GRANTED);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void sixMonthRefund_shouldHoldCurrentCreditsAndReconcileUnknownWithoutDuplicateLedger() {
        UUID userId = createUser("six-refund-review");
        SubscriptionActivationResult activation = activationService.activate(userId, ProductCode.PRO_SIX_MONTH);
        SubscriptionPeriod current = activation.periods().getFirst();
        assertThat(periodGrantItemService.grantIfDue(current.getSubscriptionPeriodId(), LocalDateTime.now().plusMinutes(1)))
                .isTrue();

        Subscription review = refundService.requestRefund(activation.subscription().getSubscriptionId());
        assertThat(review.getStatus()).isEqualTo(SubscriptionStatus.REVIEW_REQUIRED);
        UUID attemptId = review.getRefundAttemptId();
        assertThat(review.getRefundAmountKrw()).isEqualTo(59_400L);
        assertThat(creditBucketRepository.findByGrantKey(
                "plan:v1:" + activation.subscription().getSubscriptionId() + ":1").orElseThrow())
                .satisfies(bucket -> {
                    assertThat(bucket.getAvailableAmount()).isZero();
                    assertThat(bucket.getRefundHeldAmount()).isEqualTo(7_000L);
                });

        subscriptionRefundAdapter.setOutcome(activation.subscription().getSubscriptionId(), RefundOutcome.SUCCEEDED);
        assertThat(refundReconciliationService.reconcileReviews()).isEqualTo(1);
        Subscription refunded = subscriptionRepository.findById(activation.subscription().getSubscriptionId()).orElseThrow();
        assertThat(refunded.getStatus()).isEqualTo(SubscriptionStatus.REFUNDED);
        assertThat(refunded.getRefundAttemptId()).isEqualTo(attemptId);
        assertThat(periodRepository.findBySubscriptionIdOrderByPeriodIndex(refunded.getSubscriptionId()))
                .allSatisfy(period -> assertThat(period.getStatus()).isEqualTo(SubscriptionPeriodStatus.REFUNDED));
        assertThat(creditEventRepository.countByUserIdAndEventType(userId, CreditEventType.SUBSCRIPTION_REFUND))
                .isEqualTo(1L);
        assertThat(subscriptionRefundAdapter.refundCallCount(activation.subscription().getSubscriptionId()))
                .isEqualTo(1);
        assertThat(userCreditRepository.findById(userId).orElseThrow().getBalance()).isEqualTo(1_000L);
        assertThat(refundService.requestRefund(activation.subscription().getSubscriptionId()).getStatus())
                .isEqualTo(SubscriptionStatus.REFUNDED);
        assertThat(creditEventRepository.countByUserIdAndEventType(userId, CreditEventType.SUBSCRIPTION_REFUND))
                .isEqualTo(1L);
        assertThat(subscriptionRefundAdapter.refundCallCount(activation.subscription().getSubscriptionId()))
                .isEqualTo(1);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void sixMonthRefundFailure_shouldCompensateHoldAndAllowFreshAttempt() {
        UUID userId = createUser("six-refund-failure");
        SubscriptionActivationResult activation = activationService.activate(userId, ProductCode.PRO_SIX_MONTH);
        SubscriptionPeriod current = activation.periods().getFirst();
        periodGrantItemService.grantIfDue(current.getSubscriptionPeriodId(), LocalDateTime.now().plusMinutes(1));
        subscriptionRefundAdapter.setOutcome(activation.subscription().getSubscriptionId(), RefundOutcome.FAILED);

        Subscription restored = refundService.requestRefund(activation.subscription().getSubscriptionId());
        assertThat(restored.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(restored.getRefundAttemptId()).isNull();
        assertThat(creditBucketRepository.findByGrantKey(
                "plan:v1:" + activation.subscription().getSubscriptionId() + ":1").orElseThrow())
                .satisfies(bucket -> {
                    assertThat(bucket.getAvailableAmount()).isEqualTo(7_000L);
                    assertThat(bucket.getRefundHeldAmount()).isZero();
                });
        assertThat(userCreditRepository.findById(userId).orElseThrow().getBalance()).isEqualTo(8_000L);

        subscriptionRefundAdapter.setOutcome(activation.subscription().getSubscriptionId(), RefundOutcome.SUCCEEDED);
        assertThat(refundService.requestRefund(activation.subscription().getSubscriptionId()).getStatus())
                .isEqualTo(SubscriptionStatus.REFUNDED);
        assertThat(creditEventRepository.countByUserIdAndEventType(userId, CreditEventType.SUBSCRIPTION_REFUND))
                .isEqualTo(2L);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void refundFinalizeAndCompensation_shouldUsePreparationPeriodAcrossMonthBoundary() {
        UUID successUser = createUser("refund-boundary-success");
        SubscriptionActivationResult success = activationService.activate(successUser, ProductCode.PRO_SIX_MONTH);
        SubscriptionPeriod successCurrent = success.periods().getFirst();
        periodGrantItemService.grantIfDue(successCurrent.getSubscriptionPeriodId(), LocalDateTime.now().plusMinutes(1));
        LocalDateTime preparedAt = successCurrent.getPeriodStartAt().plusDays(1);
        SubscriptionRefundPreparation successPreparation = refundTransactionService.prepare(
                success.subscription().getSubscriptionId(), preparedAt);

        refundTransactionService.complete(success.subscription().getSubscriptionId(),
                successPreparation.attemptId(), successCurrent.getPeriodEndAt().plusSeconds(1));

        assertThat(creditBucketRepository.findByGrantKey(
                "plan:v1:" + success.subscription().getSubscriptionId() + ":1").orElseThrow())
                .satisfies(bucket -> {
                    assertThat(bucket.getAvailableAmount()).isZero();
                    assertThat(bucket.getRefundHeldAmount()).isZero();
                });
        assertThat(creditEventRepository.countByUserIdAndEventType(
                successUser, CreditEventType.SUBSCRIPTION_REFUND)).isEqualTo(1L);

        UUID failureUser = createUser("refund-boundary-failure");
        SubscriptionActivationResult failure = activationService.activate(failureUser, ProductCode.PRO_SIX_MONTH);
        SubscriptionPeriod failureCurrent = failure.periods().getFirst();
        periodGrantItemService.grantIfDue(failureCurrent.getSubscriptionPeriodId(), LocalDateTime.now().plusMinutes(1));
        SubscriptionRefundPreparation failurePreparation = refundTransactionService.prepare(
                failure.subscription().getSubscriptionId(), failureCurrent.getPeriodStartAt().plusDays(1));

        refundTransactionService.compensate(failure.subscription().getSubscriptionId(),
                failurePreparation.attemptId(), failureCurrent.getPeriodEndAt().plusSeconds(1));

        assertThat(creditBucketRepository.findByGrantKey(
                "plan:v1:" + failure.subscription().getSubscriptionId() + ":1").orElseThrow())
                .satisfies(bucket -> {
                    assertThat(bucket.getAvailableAmount()).isEqualTo(7_000L);
                    assertThat(bucket.getRefundHeldAmount()).isZero();
                });
        assertThat(subscriptionRepository.findById(failure.subscription().getSubscriptionId()).orElseThrow().getStatus())
                .isEqualTo(SubscriptionStatus.ACTIVE);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void sixMonthRefund_shouldRejectOutstandingCurrentReservationThenAllowAfterFullRelease() {
        UUID userId = createUser("six-refund-reserved");
        SubscriptionActivationResult activation = activationService.activate(userId, ProductCode.PRO_SIX_MONTH);
        SubscriptionPeriod current = activation.periods().getFirst();
        periodGrantItemService.grantIfDue(current.getSubscriptionPeriodId(), LocalDateTime.now().plusMinutes(1));
        UUID betaReference = UUID.randomUUID();
        creditLedgerService.reserve(userId, 1_000L, "refund-beta:" + betaReference, betaReference, "consume beta first");
        creditLedgerService.commit(betaReference);
        UUID reference = UUID.randomUUID();
        creditLedgerService.reserve(userId, 100L, "refund-reserved:" + reference, reference, "reserved");

        assertThatThrownBy(() -> refundService.requestRefund(activation.subscription().getSubscriptionId()))
                .isInstanceOf(com.java.bukae.exception.BusinessException.class)
                .extracting(error -> ((com.java.bukae.exception.BusinessException) error).getErrorCode())
                .isEqualTo(com.java.bukae.exception.ErrorCode.SUBSCRIPTION_REFUND_NOT_ALLOWED);

        creditLedgerService.releaseSystemFailure(reference);
        subscriptionRefundAdapter.setOutcome(activation.subscription().getSubscriptionId(), RefundOutcome.SUCCEEDED);
        assertThat(refundService.requestRefund(activation.subscription().getSubscriptionId()).getStatus())
                .isEqualTo(SubscriptionStatus.REFUNDED);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void concurrentCommitAndSubscriptionRefund_shouldFenceCurrentPeriodWithoutDeadlock() throws Exception {
        UUID userId = createUser("commit-refund-race");
        SubscriptionActivationResult activation = activationService.activate(userId, ProductCode.PRO_SIX_MONTH);
        SubscriptionPeriod current = activation.periods().getFirst();
        periodGrantItemService.grantIfDue(current.getSubscriptionPeriodId(), LocalDateTime.now().plusMinutes(1));
        UUID betaReference = UUID.randomUUID();
        creditLedgerService.reserve(userId, 1_000L, "race-beta:" + betaReference, betaReference, "consume beta first");
        creditLedgerService.commit(betaReference);
        UUID reference = UUID.randomUUID();
        creditLedgerService.reserve(userId, 100L, "commit-refund:" + reference, reference, "race");
        subscriptionRefundAdapter.setOutcome(activation.subscription().getSubscriptionId(), RefundOutcome.SUCCEEDED);
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<?> commit = executor.submit(() -> { start.await(); return creditLedgerService.commit(reference); });
            Future<Boolean> refund = executor.submit(() -> {
                start.await();
                try {
                    refundService.requestRefund(activation.subscription().getSubscriptionId());
                    return true;
                } catch (com.java.bukae.exception.BusinessException exception) {
                    return false;
                }
            });
            start.countDown();
            commit.get(10, TimeUnit.SECONDS);
            refund.get(10, TimeUnit.SECONDS);
        }
        assertThat(periodRepository.findById(current.getSubscriptionPeriodId()).orElseThrow().getStatus())
                .isEqualTo(SubscriptionPeriodStatus.GRANTED);
        assertThat(creditEventRepository.findByReferenceIdAndEventType(reference, CreditEventType.RESERVATION)
                .orElseThrow().getCommittedAmount()).isEqualTo(100L);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void poisonExpiry_shouldNotBlockHealthyBucketAcrossConcurrentSchedulers() throws Exception {
        LocalDateTime now = LocalDateTime.now(ApplicationClockConfig.SEOUL_ZONE);
        UUID poisonUser = createUser("poison-expiry");
        betaCreditGrantService.ensureGranted(poisonUser);
        UUID poisonBucketId = UUID.randomUUID();
        creditBucketRepository.saveAndFlush(com.java.bukae.user.entity.credit.CreditBucket.builder()
                .bucketId(poisonBucketId).userId(poisonUser).bucketType(CreditBucketType.PRO_PLAN)
                .grantKey("poison-expiry:" + poisonBucketId).grantedAmount(7_000L)
                .availableAmount(7_000L).reservedAmount(0L).grantedAt(now.minusMonths(4))
                .expiresAt(now.minusDays(2)).build());

        UUID healthyUser = createUser("healthy-expiry");
        UUID subscriptionId = UUID.randomUUID();
        UUID periodId = UUID.randomUUID();
        creditLedgerService.grantPlan(healthyUser, subscriptionId, 1, periodId, 7_000L,
                now.minusMonths(3), now.minusMonths(4));
        com.java.bukae.user.entity.credit.CreditBucket healthyBucket = creditBucketRepository
                .findByGrantKey("plan:v1:" + subscriptionId + ":1").orElseThrow();

        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<?> first = executor.submit(() -> { start.await(); subscriptionCreditScheduler.expirePlanCredits(); return null; });
            Future<?> second = executor.submit(() -> { start.await(); subscriptionCreditScheduler.expirePlanCredits(); return null; });
            start.countDown();
            first.get();
            second.get();
        }

        assertThat(creditBucketRepository.findById(poisonBucketId).orElseThrow().getAvailableAmount()).isEqualTo(7_000L);
        assertThat(creditBucketRepository.findById(healthyBucket.getBucketId()).orElseThrow().getAvailableAmount()).isZero();
        assertThat(creditEventRepository.countByUserIdAndEventType(healthyUser, CreditEventType.EXPIRY)).isEqualTo(1L);
        assertThat(userCreditRepository.findById(healthyUser).orElseThrow().getBalance()).isEqualTo(1_000L);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void duplicateExpiryClaim_shouldSkipBeforeWaitingOnWalletRow() throws Exception {
        LocalDateTime now = LocalDateTime.now(ApplicationClockConfig.SEOUL_ZONE);
        UUID userId = createUser("expiry-nonblocking");
        UUID subscriptionId = UUID.randomUUID();
        creditLedgerService.grantPlan(userId, subscriptionId, 1, UUID.randomUUID(), 7_000L,
                now.minusMonths(3), now.minusMonths(4));
        com.java.bukae.user.entity.credit.CreditBucket bucket = creditBucketRepository
                .findByGrantKey("plan:v1:" + subscriptionId + ":1").orElseThrow();
        CountDownLatch claimed = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<?> holder = executor.submit(() -> {
                new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                    assertThat(creditBucketRepository.tryLockExpiryBucket(bucket.getBucketId())).isTrue();
                    userCreditRepository.findByIdForUpdate(userId).orElseThrow();
                    claimed.countDown();
                    try { release.await(); } catch (InterruptedException exception) { throw new RuntimeException(exception); }
                });
                return null;
            });
            claimed.await();
            Future<java.util.Optional<CreditEvent>> duplicate = executor.submit(() ->
                    creditExpiryService.expireAvailable(bucket.getBucketId(), now));
            assertThat(duplicate.get(1, TimeUnit.SECONDS)).isEmpty();
            release.countDown();
            holder.get();
        }
        assertThat(creditExpiryService.expireAvailable(bucket.getBucketId(), now)).isPresent();
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void planGrant_shouldRollbackLedgerAndProjectionAtomically() {
        UUID userId = createUser("grant-rollback");
        UUID subscriptionId = UUID.randomUUID();
        UUID periodId = UUID.randomUUID();
        String grantKey = "plan:v1:" + subscriptionId + ":1";
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
            LocalDateTime grantedAt = LocalDateTime.now(ApplicationClockConfig.SEOUL_ZONE);
            creditLedgerService.grantPlan(userId, subscriptionId, 1, periodId, 7_000L,
                    grantedAt.plusMonths(1), grantedAt);
            throw new IllegalStateException("force rollback after grant");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(userCreditRepository.findById(userId)).isEmpty();
        assertThat(creditBucketRepository.countByUserId(userId)).isZero();
        assertThat(creditEventRepository.findByIdempotencyKey(grantKey)).isEmpty();
        assertThat(creditAllocationRepository.countByUserId(userId)).isZero();
        assertThat(creditHistoryRepository.countByUserId(userId)).isZero();
    }

    private Subscription saveSubscriptionWithPeriods(
            UUID userId, SubscriptionStatus status, LocalDateTime startAt, int months) {
        UUID subscriptionId = UUID.randomUUID();
        Subscription subscription = subscriptionRepository.saveAndFlush(Subscription.builder()
                .subscriptionId(subscriptionId).userId(userId).productCode(
                        months == 1 ? ProductCode.PRO_MONTHLY : ProductCode.PRO_SIX_MONTH)
                .status(status).serviceStartAt(startAt).serviceEndAt(startAt.plusMonths(months))
                .totalPriceKrw(months == 1 ? 15_900L : 59_400L).monthlyCredits(7_000L)
                .termMonths(months).periodCount(months)
                .refundPerPeriodKrw(months == 1 ? 15_900L : 9_900L).policyVersion("v1").build());
        List<SubscriptionPeriod> periods = new ArrayList<>();
        for (int index = 1; index <= months; index++) {
            periods.add(SubscriptionPeriod.builder()
                    .subscriptionPeriodId(UUID.randomUUID()).subscriptionId(subscriptionId).userId(userId)
                    .periodIndex(index).periodStartAt(startAt.plusMonths(index - 1L))
                    .periodEndAt(startAt.plusMonths(index)).status(SubscriptionPeriodStatus.SCHEDULED)
                    .creditAmount(7_000L).refundAmountKrw(months == 1 ? 15_900L : 9_900L).build());
        }
        periodRepository.saveAllAndFlush(periods);
        return subscription;
    }

    private List<UUID> expiredCandidateIds(LocalDateTime now) {
        return creditBucketRepository.findExpiredPlanBucketCandidatesAfter(
                        now, LocalDateTime.of(1970, 1, 1, 0, 0), new UUID(0L, 0L), 100)
                .stream().map(CreditBucketRepository.ExpiredBucketCandidate::getBucketId).toList();
    }

    private UUID createUser(String prefix) {
        String suffix = UUID.randomUUID().toString();
        return userRepository.saveAndFlush(User.builder()
                .email(prefix + "-" + suffix + "@test.local").name("Subscription Test")
                .provider("test").providerId(suffix).build()).getId();
    }

    private void validatePhase3aSchema() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        LocalContainerEntityManagerFactoryBean factory = new LocalContainerEntityManagerFactoryBean();
        factory.setPersistenceUnitName("phase3a-schema-validation");
        factory.setDataSource(dataSource);
        factory.setPackagesToScan("com.java.bukae.user.entity.credit", "com.java.bukae.user.entity.subscription");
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

    private org.testcontainers.containers.Container.ExecResult executePsql(Path host, String container) throws Exception {
        POSTGRES.copyFileToContainer(MountableFile.forHostPath(host), container);
        List<String> command = new ArrayList<>(List.of(
                "env", "PGPASSWORD=" + POSTGRES.getPassword(), "psql",
                "-U", POSTGRES.getUsername(), "-d", POSTGRES.getDatabaseName(),
                "--set", "ON_ERROR_STOP=1", "--file", container));
        return POSTGRES.execInContainer(command.toArray(String[]::new));
    }
}
