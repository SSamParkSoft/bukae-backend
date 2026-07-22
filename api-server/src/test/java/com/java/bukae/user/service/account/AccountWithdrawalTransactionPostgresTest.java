package com.java.bukae.user.service.account;

import com.java.bukae.config.JpaConfig;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectCurrentStep;
import com.java.bukae.project.entity.ProjectWorkflowOutbox;
import com.java.bukae.project.entity.ProjectWorkflowOutboxSignalType;
import com.java.bukae.project.entity.ProjectWorkflowOutboxStatus;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ProjectWorkflowOutboxRepository;
import com.java.bukae.user.entity.account.AccountIdentityTombstone;
import com.java.bukae.user.entity.account.AccountWithdrawalCleanup;
import com.java.bukae.user.entity.account.AccountWithdrawalCleanupStatus;
import com.java.bukae.user.entity.account.Role;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.entity.auth.RefreshToken;
import com.java.bukae.user.entity.billing.PaymentOrigin;
import com.java.bukae.user.entity.billing.PaymentTransaction;
import com.java.bukae.user.entity.billing.BillingProductCode;
import com.java.bukae.user.entity.billing.PaymentTransactionStatus;
import com.java.bukae.user.entity.credit.CreditAllocation;
import com.java.bukae.user.entity.credit.CreditBucket;
import com.java.bukae.user.entity.credit.CreditBucketType;
import com.java.bukae.user.entity.credit.CreditEvent;
import com.java.bukae.user.entity.credit.CreditEventStatus;
import com.java.bukae.user.entity.credit.CreditEventType;
import com.java.bukae.user.entity.credit.CreditHistory;
import com.java.bukae.user.entity.credit.CreditStatus;
import com.java.bukae.user.entity.credit.CreditType;
import com.java.bukae.user.entity.credit.UserCredit;
import com.java.bukae.user.entity.subscription.ProductCode;
import com.java.bukae.user.repository.account.AccountIdentityTombstoneRepository;
import com.java.bukae.user.repository.account.AccountWithdrawalCleanupRepository;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.auth.RefreshTokenRepository;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.repository.credit.CreditAllocationRepository;
import com.java.bukae.user.repository.credit.CreditBucketRepository;
import com.java.bukae.user.repository.credit.CreditEventRepository;
import com.java.bukae.user.repository.credit.CreditHistoryRepository;
import com.java.bukae.user.repository.credit.UserCreditRepository;
import com.java.bukae.user.service.auth.RefreshSessionService;
import com.java.bukae.user.service.auth.RefreshTokenHasher;
import com.java.bukae.user.scheduler.TokenCleanupScheduler;
import jakarta.persistence.EntityManager;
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

import java.time.LocalDateTime;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("postgres")
@DataJpaTest
@ActiveProfiles("test")
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaConfig.class, AccountLifecycleFence.class, AccountIdentityHasher.class,
        AccountWithdrawalCreditService.class, RefreshTokenHasher.class, RefreshSessionService.class,
        AccountWithdrawalService.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Timeout(value = 30, unit = TimeUnit.SECONDS)
class AccountWithdrawalTransactionPostgresTest {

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

    @Autowired private AccountWithdrawalService withdrawalService;
    @Autowired private AccountIdentityHasher identityHasher;
    @Autowired private UserRepository userRepository;
    @Autowired private ProjectRepository projectRepository;
    @Autowired private ProjectWorkflowOutboxRepository outboxRepository;
    @Autowired private PaymentTransactionRepository paymentRepository;
    @Autowired private UserCreditRepository walletRepository;
    @Autowired private CreditBucketRepository bucketRepository;
    @Autowired private CreditEventRepository eventRepository;
    @Autowired private CreditAllocationRepository allocationRepository;
    @Autowired private CreditHistoryRepository historyRepository;
    @Autowired private RefreshTokenRepository refreshTokenRepository;
    @Autowired private AccountIdentityTombstoneRepository tombstoneRepository;
    @Autowired private AccountWithdrawalCleanupRepository cleanupRepository;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private EntityManager entityManager;
    @Autowired private JdbcTemplate jdbcTemplate;

    @Test
    void withdrawal_commitsAllLockedStateAndSchedulerKeepsUnexpiredRevokedRows() {
        Fixture fixture = seedHappyFixture();

        assertThat(withdrawalService.withdraw(fixture.userId()).allowed()).isTrue();

        User withdrawn = read(() -> userRepository.findById(fixture.userId()).orElseThrow());
        assertThat(withdrawn.getStatus()).isEqualTo(UserStatus.WITHDRAWN);
        assertThat(withdrawn.getEmail()).startsWith("withdrawn+");
        assertThat(withdrawn.getProvider()).isEqualTo("withdrawn");
        assertThat(withdrawn.getWithdrawnAt()).isNotNull();
        assertThat(withdrawn.getAnonymizedAt()).isNotNull();
        assertThat(withdrawn.getAccessRevokedAt()).isNotNull();
        assertThat(withdrawn.isBetaInitialGrantEligible()).isFalse();
        assertThat(read(() -> jdbcTemplate.queryForObject(
                "SELECT count(*) FROM user_roles WHERE user_id = ?", Long.class, fixture.userId())))
                .isZero();

        ProjectWorkflowOutbox pending = read(() -> outboxRepository.findById(fixture.pendingOutboxId()).orElseThrow());
        ProjectWorkflowOutbox failed = read(() -> outboxRepository.findById(fixture.failedOutboxId()).orElseThrow());
        assertThat(pending.getStatus()).isEqualTo(ProjectWorkflowOutboxStatus.DEAD_LETTERED);
        assertThat(pending.getLastError()).isEqualTo("owner_withdrawn");
        assertThat(failed.getStatus()).isEqualTo(ProjectWorkflowOutboxStatus.DEAD_LETTERED);
        assertThat(failed.getLastError()).isEqualTo("owner_withdrawn");
        assertThat(read(() -> jdbcTemplate.queryForObject(
                "SELECT count(*) FROM payment_transactions WHERE user_id = ?", Long.class, fixture.userId())))
                .isEqualTo(1L);
        assertThat(read(() -> jdbcTemplate.queryForObject(
                "SELECT count(*) FROM account_identity_tombstones WHERE provider = ? AND provider_subject_hash = ?",
                Long.class, fixture.provider(), fixture.providerSubjectHash())))
                .isEqualTo(1L);
        assertThat(read(() -> jdbcTemplate.queryForObject(
                "SELECT count(*) FROM account_withdrawal_cleanups WHERE user_id = ?", Long.class, fixture.userId())))
                .isEqualTo(1L);
        AccountWithdrawalCleanup cleanup = read(() -> cleanupRepository.findByUserId(fixture.userId()).orElseThrow());
        assertThat(cleanup.getStatus()).isEqualTo(AccountWithdrawalCleanupStatus.PENDING);
        assertThat(cleanup.getAttempts()).isZero();
        assertThat(cleanup.getClaimToken()).isNull();
        assertThat(Duration.between(withdrawn.getWithdrawnAt(), cleanup.getNextAttemptAt()).abs().toMillis())
                .isLessThanOrEqualTo(1_000L);
        assertThat(read(() -> walletRepository.findById(fixture.userId()).orElseThrow().getBalance())).isZero();
        assertThat(read(() -> bucketRepository.findByUserId(fixture.userId())))
                .allMatch(bucket -> bucket.getAvailableAmount() == 0L);
        assertThat(read(() -> eventRepository.countByUserIdAndEventType(
                fixture.userId(), CreditEventType.ACCOUNT_WITHDRAWAL))).isEqualTo(1L);
        assertThat(read(() -> historyRepository.findByUserIdAndCreatedAtAfter(
                fixture.userId(), LocalDateTime.now().minusDays(1),
                org.springframework.data.domain.PageRequest.of(0, 20)).getContent()))
                .anyMatch(history -> history.getType() == CreditType.ACCOUNT_WITHDRAWAL
                        && history.getAmount() == -25L);
        assertThat(read(() -> jdbcTemplate.queryForObject("""
                SELECT count(*) FROM credit_events
                WHERE user_id = ? AND event_type = 'ACCOUNT_WITHDRAWAL'
                """, Long.class, fixture.userId()))).isEqualTo(1L);
        Map<String, Object> withdrawalEvent = read(() -> jdbcTemplate.queryForMap("""
                SELECT event_id, status, requested_amount, committed_amount, released_amount, balance_snapshot,
                       idempotency_key, reference_id, settlement_reason
                FROM credit_events
                WHERE user_id = ? AND event_type = 'ACCOUNT_WITHDRAWAL'
                """, fixture.userId()));
        assertThat(withdrawalEvent).containsEntry("status", "SETTLED")
                .containsEntry("requested_amount", 25L)
                .containsEntry("committed_amount", 25L)
                .containsEntry("released_amount", 0L)
                .containsEntry("balance_snapshot", 0L)
                .containsEntry("idempotency_key", "account-withdrawal:v1:" + fixture.userId())
                .containsEntry("reference_id", fixture.userId())
                .containsEntry("settlement_reason", "SUCCESS");
        Map<String, Object> withdrawalHistory = read(() -> jdbcTemplate.queryForMap("""
                SELECT id, status, amount, balance_snapshot, reference_id
                FROM credit_history
                WHERE user_id = ? AND type = 'ACCOUNT_WITHDRAWAL' AND reference_id = ?
                """, fixture.userId(), fixture.userId()));
        assertThat(withdrawalHistory).containsEntry("status", "SUCCESS")
                .containsEntry("amount", -25L)
                .containsEntry("balance_snapshot", 0L)
                .containsEntry("reference_id", fixture.userId());
        assertThat(read(() -> jdbcTemplate.queryForList("""
                SELECT credit_bucket_id, allocated_amount, committed_amount, released_amount,
                       credit_event_id, user_id
                FROM credit_allocations
                WHERE user_id = ? AND credit_event_id = ?
                ORDER BY credit_bucket_id
                """, fixture.userId(), withdrawalEvent.get("event_id")))).satisfies(rows -> {
                    assertThat(rows).hasSize(2);
                    long total = 0L;
                    for (Map<String, Object> row : rows) {
                        UUID bucketId = (UUID) row.get("credit_bucket_id");
                        Long expected = fixture.bucketAmounts().get(bucketId);
                        assertThat(expected).as("allocation for bucket %s", bucketId).isNotNull();
                        assertThat(row).containsEntry("allocated_amount", expected)
                                .containsEntry("committed_amount", expected)
                                .containsEntry("released_amount", 0L)
                                .containsEntry("credit_event_id", withdrawalEvent.get("event_id"))
                                .containsEntry("user_id", fixture.userId());
                        total += expected;
                    }
                    assertThat(total).isEqualTo(25L);
                });
        assertThat(read(() -> jdbcTemplate.queryForMap("""
                SELECT event_id, event_type, status, requested_amount, committed_amount,
                       released_amount, balance_snapshot, idempotency_key
                FROM credit_events WHERE event_id = ?
                """, fixture.seedEventId()))).isEqualTo(fixture.seedEventBefore());
        assertThat(read(() -> jdbcTemplate.queryForMap("""
                SELECT id, type, status, amount, balance_snapshot, description
                FROM credit_history WHERE id = ?
                """, fixture.seedHistoryId()))).isEqualTo(fixture.seedHistoryBefore());
        assertThat(read(() -> jdbcTemplate.queryForMap("""
                SELECT allocation_id, allocated_amount, committed_amount, released_amount,
                       credit_event_id, credit_bucket_id
                FROM credit_allocations WHERE allocation_id = ?
                """, fixture.seedAllocationId()))).isEqualTo(fixture.seedAllocationBefore());
        assertThat(read(() -> tombstoneRepository.findByProviderAndProviderSubjectHash(
                "google", fixture.providerSubjectHash()).orElseThrow().isBetaGranted())).isTrue();

        LocalDateTime beforeCleanup = LocalDateTime.now();
        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                new TokenCleanupScheduler(refreshTokenRepository).cleanupExpiredTokens());
        assertThat(read(() -> refreshTokenRepository.findById(fixture.unexpiredTokenId()).orElseThrow().getRevokedAt()))
                .isNotNull();
        assertThat(read(() -> refreshTokenRepository.findById(fixture.activeTokenId()).orElseThrow().getRevokedAt()))
                .isNotNull();
        assertThat(read(() -> refreshTokenRepository.findById(fixture.expiredTokenId()))).isEmpty();
        assertThat(beforeCleanup).isNotNull();
    }

    @Test
    void sameIdentitySecondWithdrawalReusesTombstoneAndNeverRegrantsBeta() {
        Fixture fixture = seedHappyFixture();

        assertThat(withdrawalService.withdraw(fixture.userId()).allowed()).isTrue();
        long grantEventCount = read(() -> eventRepository.countByUserIdAndEventType(
                fixture.userId(), CreditEventType.GRANT));
        long bucketCount = read(() -> bucketRepository.countByUserId(fixture.userId()));

        User replacement = tx(() -> userRepository.save(User.builder()
                .email("replacement-" + UUID.randomUUID() + "@test.local")
                .name("Replacement")
                .provider(fixture.provider())
                .providerId(fixture.providerSubject())
                .betaInitialGrantEligible(false)
                .build()));

        assertThat(withdrawalService.withdraw(replacement.getId()).allowed()).isTrue();

        assertThat(read(() -> jdbcTemplate.queryForObject(
                "SELECT count(*) FROM account_identity_tombstones WHERE provider = ? AND provider_subject_hash = ?",
                Long.class, fixture.provider(), fixture.providerSubjectHash()))).isEqualTo(1L);
        AccountIdentityTombstone tombstone = read(() -> tombstoneRepository
                .findByProviderAndProviderSubjectHash(fixture.provider(), fixture.providerSubjectHash())
                .orElseThrow());
        assertThat(tombstone.getWithdrawnUserId()).isEqualTo(replacement.getId());
        assertThat(tombstone.isBetaGranted()).isTrue();
        assertThat(read(() -> jdbcTemplate.queryForObject(
                "SELECT count(*) FROM account_withdrawal_cleanups", Long.class))).isEqualTo(2L);
        assertThat(read(() -> eventRepository.countByUserIdAndEventType(
                fixture.userId(), CreditEventType.GRANT))).isEqualTo(grantEventCount);
        assertThat(read(() -> bucketRepository.countByUserId(fixture.userId()))).isEqualTo(bucketCount);
        assertThat(read(() -> walletRepository.findById(replacement.getId()).orElseThrow().getBalance())).isZero();
        assertThat(read(() -> bucketRepository.countByUserId(replacement.getId()))).isZero();
        assertThat(read(() -> eventRepository.countByUserIdAndEventType(
                replacement.getId(), CreditEventType.GRANT))).isZero();
    }

    @Test
    void lateCleanupFailure_rollsBackEveryWithdrawalMutation() {
        Fixture fixture = seedHappyFixture();
        installCleanupFailureTrigger();
        try {
            assertThatThrownBy(() -> withdrawalService.withdraw(fixture.userId()))
                    .isInstanceOf(RuntimeException.class);

            assertThat(read(() -> userRepository.findById(fixture.userId()).orElseThrow().getStatus()))
                    .isEqualTo(UserStatus.ACTIVE);
            assertThat(read(() -> outboxRepository.findById(fixture.pendingOutboxId()).orElseThrow().getStatus()))
                    .isEqualTo(ProjectWorkflowOutboxStatus.PENDING);
            assertThat(read(() -> outboxRepository.findById(fixture.failedOutboxId()).orElseThrow().getStatus()))
                    .isEqualTo(ProjectWorkflowOutboxStatus.FAILED);
            assertThat(read(() -> tombstoneRepository.findByProviderAndProviderSubjectHash(
                    fixture.provider(), fixture.providerSubjectHash()))).isEmpty();
            assertThat(read(() -> walletRepository.findById(fixture.userId()).orElseThrow().getBalance()))
                    .isEqualTo(25L);
            assertThat(read(() -> bucketRepository.findByUserId(fixture.userId())))
                    .allMatch(bucket -> fixture.bucketAmounts().get(bucket.getBucketId())
                            .equals(bucket.getAvailableAmount()));
            assertThat(read(() -> jdbcTemplate.queryForObject(
                    "SELECT count(*) FROM payment_transactions WHERE user_id = ?", Long.class, fixture.userId())))
                    .isEqualTo(1L);
            assertThat(read(() -> refreshTokenRepository.findById(fixture.activeTokenId()).orElseThrow().getRevokedAt()))
                    .isNull();
            assertThat(read(() -> refreshTokenRepository.findById(fixture.unexpiredTokenId()).orElseThrow().getRevokedAt()))
                    .isNotNull();
            assertThat(read(() -> jdbcTemplate.queryForObject(
                    "SELECT count(*) FROM user_roles WHERE user_id = ?", Long.class, fixture.userId())))
                    .isEqualTo(1L);
            assertThat(read(() -> cleanupRepository.findByUserId(fixture.userId()))).isEmpty();
            assertThat(read(() -> eventRepository.countByUserIdAndEventType(
                    fixture.userId(), CreditEventType.ACCOUNT_WITHDRAWAL))).isZero();
            assertThat(read(() -> jdbcTemplate.queryForObject("""
                    SELECT count(*) FROM credit_history
                    WHERE user_id = ? AND type = 'ACCOUNT_WITHDRAWAL'
                    """, Long.class, fixture.userId()))).isZero();
        } finally {
            dropCleanupFailureTrigger();
        }
    }

    @Test
    void withdrawal_failure_rollsBackOutboxTombstoneAndUserMutation() {
        Fixture fixture = seedMismatchedCreditFixture();

        assertThatThrownBy(() -> withdrawalService.withdraw(fixture.userId()))
                .isInstanceOf(RuntimeException.class);

        assertThat(read(() -> userRepository.findById(fixture.userId()).orElseThrow().getStatus()))
                .isEqualTo(UserStatus.ACTIVE);
        assertThat(read(() -> outboxRepository.findById(fixture.pendingOutboxId()).orElseThrow().getStatus()))
                .isEqualTo(ProjectWorkflowOutboxStatus.PENDING);
        assertThat(read(() -> tombstoneRepository.findByProviderAndProviderSubjectHash(
                "google", fixture.providerSubjectHash()))).isEmpty();
        assertThat(read(() -> cleanupRepository.findByUserId(fixture.userId()))).isEmpty();
        assertThat(read(() -> walletRepository.findById(fixture.userId()).orElseThrow().getBalance())).isEqualTo(10L);
    }

    @Test
    void dispatchingOutboxRemainsBlockerAndIsNeverChanged() {
        Fixture fixture = seedDispatchingFixture();

        assertThat(withdrawalService.withdraw(fixture.userId()).allowed()).isFalse();
        assertThat(read(() -> outboxRepository.findById(fixture.pendingOutboxId()).orElseThrow().getStatus()))
                .isEqualTo(ProjectWorkflowOutboxStatus.DISPATCHING);
        assertThat(read(() -> userRepository.findById(fixture.userId()).orElseThrow().getStatus()))
                .isEqualTo(UserStatus.ACTIVE);
    }

    private Fixture seedHappyFixture() {
        return tx(() -> {
            User user = userRepository.save(User.builder()
                    .email("withdrawal-" + UUID.randomUUID() + "@test.local")
                    .name("Original Name").provider("google").providerId("subject-" + UUID.randomUUID())
                    .build());
            user.addRole(Role.USER);
            Project project = Project.create(user.getId(), "completed");
            project.updateStatus(com.java.bukae.project.entity.ProjectStatus.COMPLETED, ProjectCurrentStep.RESULT);
            projectRepository.save(project);
            ProjectWorkflowOutbox pending = outboxRepository.save(ProjectWorkflowOutbox.pending(
                    project.getProjectId(), ProjectWorkflowOutboxSignalType.START_PROJECT,
                    "pending:" + UUID.randomUUID(), Map.of()));
            ProjectWorkflowOutbox failed = outboxRepository.save(ProjectWorkflowOutbox.pending(
                    project.getProjectId(), ProjectWorkflowOutboxSignalType.START_PROJECT,
                    "failed:" + UUID.randomUUID(), Map.of()));
            failed.markFailed("temporary", LocalDateTime.now());
            seedPayment(user.getId());
            CreditSeed creditSeed = seedCredit(user.getId(), 25L, 25L);
            RefreshToken active = activeToken(user.getId(), LocalDateTime.now().plusDays(2));
            RefreshToken unexpired = revokedToken(user.getId(), LocalDateTime.now().plusDays(2));
            RefreshToken expired = revokedToken(user.getId(), LocalDateTime.now().minusMinutes(1));
            entityManager.flush();
            Map<String, Object> seedEventBefore = jdbcTemplate.queryForMap("""
                    SELECT event_id, event_type, status, requested_amount, committed_amount,
                           released_amount, balance_snapshot, idempotency_key
                    FROM credit_events WHERE event_id = ?
                    """, creditSeed.eventId());
            Map<String, Object> seedHistoryBefore = jdbcTemplate.queryForMap("""
                    SELECT id, type, status, amount, balance_snapshot, description
                    FROM credit_history WHERE id = ?
                    """, creditSeed.historyId());
            Map<String, Object> seedAllocationBefore = jdbcTemplate.queryForMap("""
                    SELECT allocation_id, allocated_amount, committed_amount, released_amount,
                           credit_event_id, credit_bucket_id
                    FROM credit_allocations WHERE allocation_id = ?
                    """, creditSeed.allocationId());
            return new Fixture(user.getId(), "google", user.getProviderId(),
                    identityHasher.hash("google", user.getProviderId()), pending.getOutboxId(),
                    failed.getOutboxId(), active.getId(), unexpired.getId(), expired.getId(),
                    creditSeed.eventId(), creditSeed.historyId(), creditSeed.allocationId(),
                    creditSeed.bucketAmounts(), seedEventBefore, seedHistoryBefore, seedAllocationBefore);
        });
    }

    private Fixture seedMismatchedCreditFixture() {
        return tx(() -> {
            User user = userRepository.save(User.builder()
                    .email("withdrawal-mismatch-" + UUID.randomUUID() + "@test.local")
                    .name("Mismatch").provider("google").providerId("subject-" + UUID.randomUUID())
                    .build());
            Project project = Project.create(user.getId(), "completed");
            project.updateStatus(com.java.bukae.project.entity.ProjectStatus.COMPLETED, ProjectCurrentStep.RESULT);
            projectRepository.save(project);
            ProjectWorkflowOutbox pending = outboxRepository.save(ProjectWorkflowOutbox.pending(
                    project.getProjectId(), ProjectWorkflowOutboxSignalType.START_PROJECT,
                    "mismatch:" + UUID.randomUUID(), Map.of()));
            seedCredit(user.getId(), 10L, 9L);
            entityManager.flush();
            return new Fixture(user.getId(), "google", user.getProviderId(),
                    identityHasher.hash("google", user.getProviderId()), pending.getOutboxId(),
                    pending.getOutboxId(), null, null, null, null, null, null,
                    Map.of(), null, null, null);
        });
    }

    private Fixture seedDispatchingFixture() {
        return tx(() -> {
            User user = userRepository.save(User.builder()
                    .email("withdrawal-dispatching-" + UUID.randomUUID() + "@test.local")
                    .name("Dispatching").provider("google").providerId("subject-" + UUID.randomUUID())
                    .build());
            Project project = Project.create(user.getId(), "completed");
            project.updateStatus(com.java.bukae.project.entity.ProjectStatus.COMPLETED, ProjectCurrentStep.RESULT);
            projectRepository.save(project);
            ProjectWorkflowOutbox outbox = outboxRepository.save(ProjectWorkflowOutbox.pending(
                    project.getProjectId(), ProjectWorkflowOutboxSignalType.START_PROJECT,
                    "dispatching:" + UUID.randomUUID(), Map.of()));
            outbox.markDispatching();
            entityManager.flush();
            return new Fixture(user.getId(), "google", user.getProviderId(),
                    identityHasher.hash("google", user.getProviderId()), outbox.getOutboxId(),
                    outbox.getOutboxId(), null, null, null, null, null, null,
                    Map.of(), null, null, null);
        });
    }

    private void seedPayment(UUID userId) {
        paymentRepository.save(PaymentTransaction.builder()
                .paymentTransactionId(UUID.randomUUID()).userId(userId).productCode(BillingProductCode.PRO_MONTHLY)
                .status(PaymentTransactionStatus.PAID).paymentOrigin(PaymentOrigin.MANUAL_TEST)
                .amountKrw(13_800L).currency("KRW").idempotencyKey("payment:" + UUID.randomUUID())
                .statusChangedAt(LocalDateTime.now()).paidAt(LocalDateTime.now()).build());
    }

    private CreditSeed seedCredit(UUID userId, long balance, long available) {
        walletRepository.insertIfAbsent(userId);
        UserCredit wallet = walletRepository.findByIdForUpdate(userId).orElseThrow();
        CreditHistory history = historyRepository.saveAndFlush(CreditHistory.builder()
                .userId(userId).type(CreditType.EVENT).status(CreditStatus.SUCCESS).amount(balance)
                .balanceSnapshot(balance).description("seed").build());
        wallet.addBalance(balance, history.getId());
        List<BucketSeed> bucketSeeds = balance == 25L && available == 25L
                ? List.of(new BucketSeed(CreditBucketType.BETA, 10L),
                new BucketSeed(CreditBucketType.PRO_PLAN, 15L))
                : List.of(new BucketSeed(CreditBucketType.BETA, balance));
        Map<UUID, Long> bucketAmounts = new java.util.LinkedHashMap<>();
        UUID firstEventId = null;
        UUID firstAllocationId = null;
        for (BucketSeed bucketSeed : bucketSeeds) {
            long bucketAvailable = bucketSeeds.size() == 1 ? available : bucketSeed.amount();
            CreditBucket bucket = bucketRepository.save(CreditBucket.builder()
                    .bucketId(UUID.randomUUID()).userId(userId).bucketType(bucketSeed.type())
                    .grantKey(bucketSeed.type().name().toLowerCase() + ":v1:" + userId)
                    .grantedAmount(bucketSeed.amount()).availableAmount(bucketAvailable)
                    .reservedAmount(0L).refundHeldAmount(0L).grantedAt(LocalDateTime.now()).build());
            CreditEvent event = eventRepository.save(CreditEvent.builder()
                    .eventId(UUID.randomUUID()).userId(userId).eventType(CreditEventType.GRANT)
                    .status(CreditEventStatus.SETTLED).requestedAmount(bucketSeed.amount()).committedAmount(bucketSeed.amount())
                    .releasedAmount(0L).balanceSnapshot(balance).idempotencyKey("grant:" + UUID.randomUUID())
                    .description("seed grant").build());
            CreditAllocation allocation = allocationRepository.save(CreditAllocation.builder().allocationId(UUID.randomUUID()).userId(userId)
                    .creditEventId(event.getEventId()).creditBucketId(bucket.getBucketId())
                    .allocatedAmount(bucketSeed.amount()).committedAmount(bucketSeed.amount()).releasedAmount(0L).build());
            bucketAmounts.put(bucket.getBucketId(), bucketSeed.amount());
            if (firstEventId == null) {
                firstEventId = event.getEventId();
                firstAllocationId = allocation.getAllocationId();
            }
        }
        return new CreditSeed(firstEventId, history.getId(), firstAllocationId, bucketAmounts);
    }

    private RefreshToken revokedToken(UUID userId, LocalDateTime expiresAt) {
        RefreshToken token = RefreshToken.issue(userId, "token:" + UUID.randomUUID(), UUID.randomUUID(),
                expiresAt, null, null);
        token.revoke();
        return refreshTokenRepository.save(token);
    }

    private RefreshToken activeToken(UUID userId, LocalDateTime expiresAt) {
        return refreshTokenRepository.save(RefreshToken.issue(userId, "active-token:" + UUID.randomUUID(),
                UUID.randomUUID(), expiresAt, null, null));
    }

    private void installCleanupFailureTrigger() {
        tx(() -> {
            jdbcTemplate.execute("""
                    CREATE OR REPLACE FUNCTION fail_account_withdrawal_cleanup() RETURNS trigger
                    LANGUAGE plpgsql AS $$
                    BEGIN
                        RAISE EXCEPTION 'forced account withdrawal cleanup failure';
                    END;
                    $$
                    """);
            jdbcTemplate.execute("""
                    CREATE TRIGGER account_withdrawal_cleanup_failure
                    BEFORE INSERT ON account_withdrawal_cleanups
                    FOR EACH ROW EXECUTE FUNCTION fail_account_withdrawal_cleanup()
                    """);
            return null;
        });
    }

    private void dropCleanupFailureTrigger() {
        tx(() -> {
            jdbcTemplate.execute("DROP TRIGGER IF EXISTS account_withdrawal_cleanup_failure ON account_withdrawal_cleanups");
            jdbcTemplate.execute("DROP FUNCTION IF EXISTS fail_account_withdrawal_cleanup()");
            return null;
        });
    }

    private <T> T tx(java.util.function.Supplier<T> callback) {
        return new TransactionTemplate(transactionManager).execute(status -> callback.get());
    }

    private <T> T read(java.util.function.Supplier<T> callback) {
        return tx(callback);
    }

    private record BucketSeed(CreditBucketType type, long amount) {
    }

    private record CreditSeed(UUID eventId, Long historyId, UUID allocationId, Map<UUID, Long> bucketAmounts) {
    }

    private record Fixture(UUID userId, String provider, String providerSubject, String providerSubjectHash,
                           UUID pendingOutboxId, UUID failedOutboxId, Long activeTokenId,
                           Long unexpiredTokenId, Long expiredTokenId, UUID seedEventId, Long seedHistoryId,
                           UUID seedAllocationId, Map<UUID, Long> bucketAmounts,
                           Map<String, Object> seedEventBefore,
                           Map<String, Object> seedHistoryBefore, Map<String, Object> seedAllocationBefore) {
    }
}
