package com.java.bukae.security.oauth;

import com.java.bukae.config.JpaConfig;
import com.java.bukae.security.oauth.dto.OAuthAttributes;
import com.java.bukae.user.entity.account.Role;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.repository.auth.RefreshTokenRepository;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.service.account.AccountIdentityHasher;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.plan.PlanAccessService;
import com.java.bukae.user.service.subscription.CurrentSubscriptionStateService;
import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.user.service.account.AccountWithdrawalService;
import com.java.bukae.user.service.auth.RefreshSessionService;
import com.java.bukae.user.service.auth.RefreshTokenHasher;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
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

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("postgres")
@DataJpaTest
@ActiveProfiles("test")
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaConfig.class, AccountIdentityHasher.class, AccountLifecycleFence.class,
        OAuth2UserProcessingService.class, PlanAccessService.class,
        CurrentSubscriptionStateService.class, ApplicationClockConfig.class,
        RefreshTokenHasher.class, RefreshSessionService.class, AccountWithdrawalService.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Timeout(value = 30, unit = TimeUnit.SECONDS)
class OAuth2UserProcessingServicePostgresTest {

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
    @Autowired private OAuth2UserProcessingService processingService;
    @Autowired private AccountWithdrawalService withdrawalService;
    @Autowired private RefreshSessionService refreshSessionService;
    @Autowired private RefreshTokenRepository refreshTokenRepository;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private EntityManager entityManager;
    @Autowired private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    @Test
    void exactIdentityUpdateUsesPlainRowLockThenInitializesRolesOnPostgres() {
        User seeded = tx(() -> {
            User user = userRepository.save(User.builder()
                    .email("oauth-lock-" + UUID.randomUUID() + "@test.local")
                    .name("Before")
                    .provider("google")
                    .providerId("subject-" + UUID.randomUUID())
                    .build());
            user.addRole(Role.USER);
            entityManager.flush();
            return user;
        });

        OAuthAttributes attributes = OAuthAttributes.builder()
                .provider("google")
                .providerId(seeded.getProviderId())
                .name("After")
                .email(seeded.getEmail())
                .picture("https://example.test/updated.png")
                .attributes(Map.of("sub", seeded.getProviderId()))
                .nameAttributeKey("sub")
                .build();

        User updated = tx(() -> processingService.processUser(attributes));

        assertThat(updated.getId()).isEqualTo(seeded.getId());
        assertThat(updated.getName()).isEqualTo("After");
        assertThat(updated.getRoles()).containsExactly(Role.USER);
        User persisted = tx(() -> userRepository.findWithRolesById(seeded.getId()).orElseThrow());
        assertThat(persisted.getName()).isEqualTo("After");
        assertThat(persisted.getRoles()).containsExactly(Role.USER);
    }

    @Test
    void loginFirst_actualRefreshIssueHoldsFence_thenWithdrawalWaitsAndRevokesToken() throws Exception {
        User seeded = seedUser("login-first");
        CountDownLatch loginApplied = new CountDownLatch(1);
        CountDownLatch releaseLogin = new CountDownLatch(1);
        AtomicReference<Long> tokenId = new AtomicReference<>();

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<?> login = executor.submit(() -> {
                tx(() -> {
                    RefreshSessionService.IssuedRefreshToken issued = refreshSessionService.issueForLogin(seeded.getId(), null);
                    tokenId.set(issued.entityId());
                    loginApplied.countDown();
                    await(releaseLogin);
                    return null;
                });
                return null;
            });
            await(loginApplied);
            Future<?> withdrawal = executor.submit(() -> withdrawalService.withdraw(seeded.getId()));
            assertThat(awaitAdvisoryWaiter()).isTrue();
            releaseLogin.countDown();

            login.get(8, TimeUnit.SECONDS);
            withdrawal.get(8, TimeUnit.SECONDS);
        }

        assertThat(tokenId.get()).isNotNull();
        assertThat(tx(() -> refreshTokenRepository.findById(tokenId.get()).orElseThrow().getRevokedAt()))
                .isNotNull();
        assertThat(tx(() -> userRepository.findById(seeded.getId()).orElseThrow().getStatus()))
                .isEqualTo(UserStatus.WITHDRAWN);
    }

    @Test
    void withdrawalFirst_actualWithdrawHoldsFence_thenOldLoginCannotIssueToken() throws Exception {
        User seeded = seedUser("withdrawal-first-login");
        CountDownLatch withdrawalApplied = new CountDownLatch(1);
        CountDownLatch releaseWithdrawal = new CountDownLatch(1);

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<?> withdrawal = executor.submit(() -> {
                tx(() -> {
                    withdrawalService.withdraw(seeded.getId());
                    withdrawalApplied.countDown();
                    await(releaseWithdrawal);
                    return null;
                });
                return null;
            });
            await(withdrawalApplied);
            Future<Throwable> login = executor.submit(() -> capture(() ->
                    tx(() -> refreshSessionService.issueForLogin(seeded.getId(), null))));
            assertThat(awaitAdvisoryWaiter()).isTrue();
            releaseWithdrawal.countDown();

            withdrawal.get(8, TimeUnit.SECONDS);
            assertThat(login.get(8, TimeUnit.SECONDS)).isNotNull();
        }

        assertThat(tx(() -> jdbcTemplate.queryForObject(
                "SELECT count(*) FROM refresh_tokens WHERE user_id = ?", Long.class, seeded.getId())))
                .isZero();
        assertThat(tx(() -> userRepository.findById(seeded.getId()).orElseThrow().getStatus()))
                .isEqualTo(UserStatus.WITHDRAWN);
    }

    @Test
    void oauthUpdateFirst_actualProcessHoldsFence_thenWithdrawalStillWins() throws Exception {
        User seeded = seedUser("oauth-update-first");
        OAuthAttributes attributes = attributesFor(seeded, "Updated");
        CountDownLatch oauthApplied = new CountDownLatch(1);
        CountDownLatch releaseOauth = new CountDownLatch(1);

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<?> oauth = executor.submit(() -> {
                tx(() -> {
                    processingService.processUser(attributes);
                    oauthApplied.countDown();
                    await(releaseOauth);
                    return null;
                });
                return null;
            });
            await(oauthApplied);
            Future<?> withdrawal = executor.submit(() -> withdrawalService.withdraw(seeded.getId()));
            assertThat(awaitAdvisoryWaiter()).isTrue();
            releaseOauth.countDown();

            oauth.get(8, TimeUnit.SECONDS);
            withdrawal.get(8, TimeUnit.SECONDS);
        }

        User finalUser = tx(() -> userRepository.findById(seeded.getId()).orElseThrow());
        assertThat(finalUser.getStatus()).isEqualTo(UserStatus.WITHDRAWN);
        assertThat(finalUser.getEmail()).startsWith("withdrawn+");
    }

    @Test
    void oauthWithdrawalFirst_actualWithdrawThenRetryCreatesNewIneligibleUser() throws Exception {
        User seeded = seedUser("oauth-withdrawal-first");
        OAuthAttributes attributes = attributesFor(seeded, "Retry");
        CountDownLatch withdrawalApplied = new CountDownLatch(1);
        CountDownLatch releaseWithdrawal = new CountDownLatch(1);

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<?> withdrawal = executor.submit(() -> {
                tx(() -> {
                    withdrawalService.withdraw(seeded.getId());
                    withdrawalApplied.countDown();
                    await(releaseWithdrawal);
                    return null;
                });
                return null;
            });
            await(withdrawalApplied);
            Future<User> retry = executor.submit(() -> tx(() -> processingService.processUser(attributes)));
            assertThat(awaitAdvisoryWaiter()).isTrue();
            releaseWithdrawal.countDown();

            withdrawal.get(8, TimeUnit.SECONDS);
            User replacement = retry.get(8, TimeUnit.SECONDS);
            assertThat(replacement.getId()).isNotEqualTo(seeded.getId());
            assertThat(replacement.isBetaTrialEligible()).isFalse();
        }

        assertThat(tx(() -> userRepository.findById(seeded.getId()).orElseThrow().getStatus()))
                .isEqualTo(UserStatus.WITHDRAWN);
    }

    private User seedUser(String prefix) {
        return tx(() -> {
            User user = userRepository.save(User.builder()
                    .email(prefix + "-" + UUID.randomUUID() + "@test.local")
                    .name("Before")
                    .provider("google")
                    .providerId(prefix + "-subject-" + UUID.randomUUID())
                    .build());
            entityManager.flush();
            return user;
        });
    }

    private OAuthAttributes attributesFor(User user, String name) {
        return OAuthAttributes.builder()
                .provider("google")
                .providerId(user.getProviderId())
                .name(name)
                .email(user.getEmail())
                .picture("https://example.test/updated.png")
                .attributes(Map.of("sub", user.getProviderId()))
                .nameAttributeKey("sub")
                .build();
    }

    private boolean awaitAdvisoryWaiter() throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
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
            assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }

    private Throwable capture(java.util.concurrent.Callable<?> callback) {
        try {
            callback.call();
            return null;
        } catch (Throwable exception) {
            return exception;
        }
    }

    private <T> T tx(java.util.function.Supplier<T> callback) {
        return new TransactionTemplate(transactionManager).execute(status -> callback.get());
    }
}
