package com.java.bukae.user.service.account;

import com.java.bukae.config.JpaConfig;
import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.user.service.plan.PlanAccessService;
import com.java.bukae.user.service.subscription.CurrentSubscriptionStateService;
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
import com.java.bukae.user.entity.subscription.ProductCode;
import com.java.bukae.user.repository.account.AccountIdentityTombstoneRepository;
import com.java.bukae.user.repository.account.AccountWithdrawalCleanupRepository;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.auth.RefreshTokenRepository;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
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
        PlanAccessService.class, CurrentSubscriptionStateService.class, ApplicationClockConfig.class,
        RefreshTokenHasher.class, RefreshSessionService.class,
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
        assertThat(withdrawn.isBetaTrialEligible()).isFalse();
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
        User replacement = tx(() -> userRepository.save(User.builder()
                .email("replacement-" + UUID.randomUUID() + "@test.local")
                .name("Replacement")
                .provider(fixture.provider())
                .providerId(fixture.providerSubject())
                .betaTrialEligible(false)
                .build()));

        assertThat(withdrawalService.withdraw(replacement.getId()).allowed()).isTrue();

        assertThat(read(() -> jdbcTemplate.queryForObject(
                "SELECT count(*) FROM account_identity_tombstones WHERE provider = ? AND provider_subject_hash = ?",
                Long.class, fixture.provider(), fixture.providerSubjectHash()))).isEqualTo(1L);
        AccountIdentityTombstone tombstone = read(() -> tombstoneRepository
                .findByProviderAndProviderSubjectHash(fixture.provider(), fixture.providerSubjectHash())
                .orElseThrow());
        assertThat(tombstone.getWithdrawnUserId()).isEqualTo(replacement.getId());
        assertThat(read(() -> jdbcTemplate.queryForObject(
                "SELECT count(*) FROM account_withdrawal_cleanups", Long.class))).isEqualTo(2L);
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
        } finally {
            dropCleanupFailureTrigger();
        }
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
            RefreshToken active = activeToken(user.getId(), LocalDateTime.now().plusDays(2));
            RefreshToken unexpired = revokedToken(user.getId(), LocalDateTime.now().plusDays(2));
            RefreshToken expired = revokedToken(user.getId(), LocalDateTime.now().minusMinutes(1));
            entityManager.flush();
            return new Fixture(user.getId(), "google", user.getProviderId(),
                    identityHasher.hash("google", user.getProviderId()), pending.getOutboxId(),
                    failed.getOutboxId(), active.getId(), unexpired.getId(), expired.getId());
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
                    outbox.getOutboxId(), null, null, null);
        });
    }

    private void seedPayment(UUID userId) {
        paymentRepository.save(PaymentTransaction.builder()
                .paymentTransactionId(UUID.randomUUID()).userId(userId).productCode(BillingProductCode.PRO_MONTHLY)
                .status(PaymentTransactionStatus.PAID).paymentOrigin(PaymentOrigin.MANUAL_TEST)
                .amountKrw(13_800L).currency("KRW").idempotencyKey("payment:" + UUID.randomUUID())
                .statusChangedAt(LocalDateTime.now()).paidAt(LocalDateTime.now()).build());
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

    private record Fixture(UUID userId, String provider, String providerSubject, String providerSubjectHash,
                           UUID pendingOutboxId, UUID failedOutboxId, Long activeTokenId,
                           Long unexpiredTokenId, Long expiredTokenId) {
    }
}
