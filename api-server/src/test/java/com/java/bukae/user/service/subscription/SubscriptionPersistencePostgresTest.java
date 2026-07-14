package com.java.bukae.user.service.subscription;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.config.JpaConfig;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.subscription.*;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.credit.CreditBucketRepository;
import com.java.bukae.user.repository.credit.CreditEventRepository;
import com.java.bukae.user.repository.credit.CreditAllocationRepository;
import com.java.bukae.user.entity.credit.CreditEventType;
import com.java.bukae.user.repository.credit.UserCreditRepository;
import com.java.bukae.user.repository.subscription.SubscriptionPeriodRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.billing.CreditPolicyCatalogV1;
import com.java.bukae.user.service.credit.BetaCreditGrantService;
import com.java.bukae.user.service.credit.CreditGrantService;
import com.java.bukae.user.service.credit.CreditReservationService;
import com.java.bukae.user.service.credit.CreditLedgerService;
import com.java.bukae.user.service.credit.CreditExpiryService;
import com.java.bukae.user.scheduler.SubscriptionCreditScheduler;
import com.java.bukae.user.entity.credit.CreditBucketType;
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
        SubscriptionPeriodGrantService.class, SubscriptionCreditScheduler.class})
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
    @Autowired SubscriptionPeriodRepository periodRepository;
    @Autowired LocalSubscriptionActivationService activationService;
    @Autowired SubscriptionPeriodGrantService periodGrantService;
    @Autowired SubscriptionPeriodGrantItemService periodGrantItemService;
    @Autowired CreditLedgerService creditLedgerService;
    @Autowired CreditExpiryService creditExpiryService;
    @Autowired SubscriptionCreditScheduler subscriptionCreditScheduler;
    @Autowired PlatformTransactionManager transactionManager;

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void phase2bSchema_shouldUpgradeToPhase3aValidateAndPreserveCreditData() throws Exception {
        jdbcTemplate.execute("DROP TABLE IF EXISTS top_up_purchases, subscription_periods, subscriptions, credit_allocations, credit_events, credit_buckets CASCADE");
        Path phase2b = Path.of(System.getProperty("user.dir"), "src", "test", "resources", "db",
                "credit-policy-v1-phase2b.sql");
        assertThat(executePsql(phase2b, "/tmp/credit-policy-v1-phase2b.sql").getExitCode()).isZero();
        ensureRefundHoldSchema();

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

        assertThat(userCreditRepository.findById(legacyUserId).orElseThrow().getBalance()).isEqualTo(legacyBalance);
        assertThat(creditBucketRepository.findById(legacyBucketId)).isPresent();
        assertThat(creditEventRepository.findById(legacyEventId)).isPresent();
        assertThat(creditEventRepository.countByUserIdAndEventType(legacyUserId, CreditEventType.GRANT)).isEqualTo(1L);
        assertThat(creditAllocationRepository.countByUserId(legacyUserId)).isEqualTo(1L);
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
        UUID userId = createUser("unique");
        SubscriptionActivationResult active = activationService.activate(userId, ProductCode.PRO_MONTHLY);
        Subscription original = active.subscription();

        Subscription duplicate = Subscription.builder()
                .subscriptionId(UUID.randomUUID()).userId(userId).productCode(ProductCode.PRO_MONTHLY)
                .status(SubscriptionStatus.CANCEL_SCHEDULED)
                .serviceStartAt(original.getServiceStartAt()).serviceEndAt(original.getServiceEndAt())
                .totalPriceKrw(13_800L).monthlyCredits(7_000L).termMonths(1).periodCount(1)
                .refundPerPeriodKrw(13_800L).policyVersion("v1").build();
        assertThatThrownBy(() -> subscriptionRepository.saveAndFlush(duplicate))
                .isInstanceOf(DataIntegrityViolationException.class);

        SubscriptionPeriod first = active.periods().getFirst();
        SubscriptionPeriod duplicatePeriod = SubscriptionPeriod.builder()
                .subscriptionPeriodId(UUID.randomUUID()).subscriptionId(original.getSubscriptionId()).userId(userId)
                .periodIndex(1).periodStartAt(first.getPeriodStartAt()).periodEndAt(first.getPeriodEndAt())
                .status(SubscriptionPeriodStatus.SCHEDULED).creditAmount(7_000L).refundAmountKrw(13_800L).build();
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
        assertThat(userCreditRepository.findById(sixMonthUser).orElseThrow().getBalance()).isEqualTo(31_000L);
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
        assertThat(userCreditRepository.findById(userId).orElseThrow().getBalance()).isEqualTo(10_000L);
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
    void planExpiry_shouldRemoveOnlyAvailableThenExpireSystemReleaseAfterGrace() {
        UUID userId = createUser("expiry");
        SubscriptionActivationResult activation = activationService.activate(userId, ProductCode.PRO_MONTHLY);
        SubscriptionPeriod grantPeriod = activation.periods().getFirst();
        LocalDateTime grantedAt = LocalDateTime.now(ApplicationClockConfig.SEOUL_ZONE).minusMonths(3).plusDays(1);
        creditLedgerService.grantPlan(userId, activation.subscription().getSubscriptionId(), 1,
                grantPeriod.getSubscriptionPeriodId(), 7_000L, grantedAt);
        String grantKey = "plan:v1:" + activation.subscription().getSubscriptionId() + ":1";
        com.java.bukae.user.entity.credit.CreditBucket plan = creditBucketRepository.findByGrantKey(grantKey).orElseThrow();
        assertThat(plan.getExpiresAt()).isEqualTo(plan.getGrantedAt().plusMonths(3));

        UUID reservationId = UUID.randomUUID();
        creditLedgerService.reserve(userId, 1_000L, "reservation:" + reservationId, reservationId, "expiry race");
        LocalDateTime firstExpiry = LocalDateTime.now(ApplicationClockConfig.SEOUL_ZONE).minusSeconds(1);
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
        assertThat(userCreditRepository.findById(userId).orElseThrow().getBalance()).isEqualTo(3_000L);
        assertThat(creditEventRepository.countByUserIdAndEventType(userId, CreditEventType.EXPIRY)).isEqualTo(1L);

        creditLedgerService.releaseSystemFailure(reservationId);
        com.java.bukae.user.entity.credit.CreditBucket released = creditBucketRepository.findById(plan.getBucketId()).orElseThrow();
        assertThat(released.getAvailableAmount()).isEqualTo(1_000L);
        assertThat(released.getReservedAmount()).isZero();
        assertThat(released.getExpiresAt()).isAfter(firstExpiry.plusHours(23));
        assertThat(expiredCandidateIds(released.getExpiresAt())).contains(plan.getBucketId());
        creditExpiryService.expireAvailable(plan.getBucketId(), released.getExpiresAt());

        assertThat(creditEventRepository.countByUserIdAndEventType(userId, CreditEventType.EXPIRY)).isEqualTo(2L);
        assertThat(userCreditRepository.findById(userId).orElseThrow().getBalance()).isEqualTo(3_000L);
        long available = creditBucketRepository.findByUserId(userId).stream()
                .mapToLong(com.java.bukae.user.entity.credit.CreditBucket::getAvailableAmount).sum();
        assertThat(available).isEqualTo(3_000L);
        assertThat(creditAllocationRepository.countByUserId(userId)).isEqualTo(5L);
        assertThat(creditHistoryRepository.countByUserId(userId)).isEqualTo(6L);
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
        creditLedgerService.grantPlan(healthyUser, subscriptionId, 1, periodId, 7_000L, now.minusMonths(4));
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
        assertThat(userCreditRepository.findById(healthyUser).orElseThrow().getBalance()).isEqualTo(3_000L);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void duplicateExpiryClaim_shouldSkipBeforeWaitingOnWalletRow() throws Exception {
        LocalDateTime now = LocalDateTime.now(ApplicationClockConfig.SEOUL_ZONE);
        UUID userId = createUser("expiry-nonblocking");
        UUID subscriptionId = UUID.randomUUID();
        creditLedgerService.grantPlan(userId, subscriptionId, 1, UUID.randomUUID(), 7_000L, now.minusMonths(4));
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
            creditLedgerService.grantPlan(userId, subscriptionId, 1, periodId, 7_000L,
                    LocalDateTime.now(ApplicationClockConfig.SEOUL_ZONE));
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
                .totalPriceKrw(months == 1 ? 13_800L : 41_400L).monthlyCredits(7_000L)
                .termMonths(months).periodCount(months)
                .refundPerPeriodKrw(months == 1 ? 13_800L : 6_900L).policyVersion("v1").build());
        List<SubscriptionPeriod> periods = new ArrayList<>();
        for (int index = 1; index <= months; index++) {
            periods.add(SubscriptionPeriod.builder()
                    .subscriptionPeriodId(UUID.randomUUID()).subscriptionId(subscriptionId).userId(userId)
                    .periodIndex(index).periodStartAt(startAt.plusMonths(index - 1L))
                    .periodEndAt(startAt.plusMonths(index)).status(SubscriptionPeriodStatus.SCHEDULED)
                    .creditAmount(7_000L).refundAmountKrw(months == 1 ? 13_800L : 6_900L).build());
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

    private org.testcontainers.containers.Container.ExecResult executePsql(Path host, String container) throws Exception {
        POSTGRES.copyFileToContainer(MountableFile.forHostPath(host), container);
        List<String> command = new ArrayList<>(List.of(
                "env", "PGPASSWORD=" + POSTGRES.getPassword(), "psql",
                "-U", POSTGRES.getUsername(), "-d", POSTGRES.getDatabaseName(),
                "--set", "ON_ERROR_STOP=1", "--file", container));
        return POSTGRES.execInContainer(command.toArray(String[]::new));
    }
}
