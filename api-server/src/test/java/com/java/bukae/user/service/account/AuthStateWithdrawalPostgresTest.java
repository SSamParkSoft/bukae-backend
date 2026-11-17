package com.java.bukae.user.service.account;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.config.JpaConfig;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.security.authstate.AuthStateCoordinator;
import com.java.bukae.security.authstate.AuthStateRedisConfiguration;
import com.java.bukae.security.authstate.AuthStateStore;
import com.java.bukae.security.authstate.AuthStateUnavailableException;
import com.java.bukae.security.jwt.JwtTokenProvider;
import com.java.bukae.security.jwt.UserAccessTokenValidator;
import com.java.bukae.user.dto.auth.TokenReissueResult;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.repository.account.AccountWithdrawalCleanupRepository;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.service.auth.AuthService;
import com.java.bukae.user.service.auth.RefreshSessionService;
import com.java.bukae.user.service.auth.RefreshTokenHasher;
import com.java.bukae.user.service.plan.PlanAccessService;
import com.java.bukae.user.service.subscription.CurrentSubscriptionStateService;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.AclSetuserArgs;
import io.lettuce.core.protocol.CommandType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

/** Enabled Redis admission must fence real withdrawal transactions, including rollback. */
@Tag("postgres")
@DataJpaTest(properties = {"app.auth-state.enabled=true", "app.auth-state.reconcile-delay-ms=3600000"})
@ActiveProfiles("test")
@Testcontainers
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaConfig.class, ApplicationClockConfig.class, AccountLifecycleFence.class,
        AccountIdentityHasher.class, PlanAccessService.class, CurrentSubscriptionStateService.class,
        RefreshTokenHasher.class, RefreshSessionService.class, AccountWithdrawalService.class,
        AuthStateRedisConfiguration.class, AuthStateCoordinator.class, UserAccessTokenValidator.class,
        JwtTokenProvider.class, AuthService.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Timeout(value = 45, unit = TimeUnit.SECONDS)
class AuthStateWithdrawalPostgresTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");
    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:8.2.11"))
            .withExposedPorts(6379)
            // Preserve the mapped port across a real Redis process restart.
            .withCommand("sh", "-c", "redis-server --appendonly yes --appendfsync always --daemonize yes "
                    + "&& exec tail -f /dev/null");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", POSTGRES::getDriverClassName);
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create");
        registry.add("spring.flyway.enabled", () -> "false");
        registry.add("app.auth-state.redis.host", REDIS::getHost);
        registry.add("app.auth-state.redis.port", () -> REDIS.getMappedPort(6379));
    }

    @Autowired UserRepository users;
    @Autowired AccountWithdrawalCleanupRepository cleanups;
    @Autowired AccountWithdrawalService withdrawal;
    @Autowired AuthService auth;
    @Autowired RefreshSessionService refresh;
    @Autowired AuthStateStore store;
    @Autowired AuthStateCoordinator coordinator;
    @Autowired UserAccessTokenValidator validator;
    @Autowired StatefulRedisConnection<String, String> redis;
    @Autowired PlatformTransactionManager transactions;
    @Autowired JdbcTemplate jdbc;
    TransactionTemplate tx;

    @BeforeEach
    void setUp() {
        tx = new TransactionTemplate(transactions);
        redis.sync().aclSetuser("default", new AclSetuserArgs().addCommand(CommandType.EVAL));
        redis.sync().flushdb();
    }

    @Test
    void warmedActiveIsDeniedDuringActualWithdrawalAndAfterCommit() throws Exception {
        User user = activeUser();
        Jwt oldJwt = oldJwt(user.getId());
        warm(oldJwt);
        CountDownLatch preblocked = new CountDownLatch(1);
        CountDownLatch commit = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<?> mutation = pool.submit(() -> tx.executeWithoutResult(status -> {
                assertThat(withdrawal.withdraw(user.getId()).allowed()).isTrue();
                preblocked.countDown();
                awaitLatch(commit);
            }));
            try {
                awaitLatch(preblocked);
                // Another connection still sees ACTIVE: Redis must close this uncommitted gap.
                assertThat(dbStatus(user.getId())).isEqualTo(UserStatus.ACTIVE);
                Future<?> concurrentRead = pool.submit(() -> assertChangingDenial(oldJwt));
                concurrentRead.get(5, TimeUnit.SECONDS);
                coordinator.reconcilePending();
                assertThat(store.read(user.getId()).phase()).isEqualTo(AuthStateStore.Phase.CHANGING);
            } finally {
                commit.countDown();
            }
            mutation.get(10, TimeUnit.SECONDS);
        }
        assertWithdrawnAndDenied(oldJwt);
    }

    @Test
    void actualRedisPreblockFailureLeavesAccountAndRefreshSessionUntouched() {
        User user = activeUser();
        TokenReissueResult login = auth.issueLoginTokens(user, null);
        Jwt oldJwt = oldJwt(user.getId());
        warm(oldJwt);
        // Real server ACL rejection exercises the Lua write boundary, not a mocked store.
        redis.sync().aclSetuser("default", new AclSetuserArgs().removeCommand(CommandType.EVAL));
        try {
            assertThatThrownBy(() -> withdrawal.withdraw(user.getId()))
                    .isInstanceOf(AuthStateUnavailableException.class);
            assertThat(dbStatus(user.getId())).isEqualTo(UserStatus.ACTIVE);
            assertThat(cleanups.findByUserId(user.getId())).isEmpty();
            assertThat(refresh.findActiveUserId(login.refreshToken())).contains(user.getId());
            User unchanged = users.findById(user.getId()).orElseThrow();
            assertThat(unchanged.getWithdrawnAt()).isNull();
            assertThat(unchanged.getAccessRevokedAt()).isNull();
            assertThat(unchanged.getEmail()).isEqualTo(user.getEmail());
        } finally {
            redis.sync().aclSetuser("default", new AclSetuserArgs().addCommand(CommandType.EVAL));
        }
        assertThat(store.read(user.getId()).status()).isEqualTo("ACTIVE");
        assertThat(validator.validate(oldJwt).hasErrors()).isFalse();
    }

    @Test
    void actualWithdrawalRollbackRetainsChangingUntilFreshReconciliation() {
        User user = activeUser();
        TokenReissueResult login = auth.issueLoginTokens(user, null);
        Jwt oldJwt = oldJwt(user.getId());
        warm(oldJwt);
        tx.executeWithoutResult(status -> {
            assertThat(withdrawal.withdraw(user.getId()).allowed()).isTrue();
            assertChangingDenial(oldJwt);
            status.setRollbackOnly();
        });
        assertThat(dbStatus(user.getId())).isEqualTo(UserStatus.ACTIVE);
        assertThat(cleanups.findByUserId(user.getId())).isEmpty();
        assertThat(refresh.findActiveUserId(login.refreshToken())).contains(user.getId());
        assertChangingDenial(oldJwt);
        coordinator.reconcilePending();
        assertThat(store.read(user.getId()).phase()).isEqualTo(AuthStateStore.Phase.READY);
        assertThat(store.read(user.getId()).status()).isEqualTo("ACTIVE");
        assertThat(store.read(user.getId()).revokedAt()).isNull();
        assertThat(validator.validate(oldJwt).hasErrors()).isFalse();
    }

    @Test
    void concurrentRealLoginAndRefreshCannotRepublishActiveAfterWithdrawal() throws Exception {
        User user = activeUser();
        TokenReissueResult login = auth.issueLoginTokens(user, null);
        Jwt oldJwt = oldJwt(user.getId());
        warm(oldJwt);
        CountDownLatch preblocked = new CountDownLatch(1);
        CountDownLatch commit = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(3)) {
            Future<?> mutation = pool.submit(() -> tx.executeWithoutResult(status -> {
                assertThat(withdrawal.withdraw(user.getId()).allowed()).isTrue();
                preblocked.countDown();
                awaitLatch(commit);
            }));
            Future<?> relogin;
            Future<?> rotation;
            try {
                awaitLatch(preblocked);
                relogin = pool.submit(() -> assertThatThrownBy(() -> auth.issueLoginTokens(user, null))
                        .isInstanceOfSatisfying(BusinessException.class,
                                error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.ACCESS_DENIED)));
                rotation = pool.submit(() -> assertThatThrownBy(() -> auth.reissue(login.refreshToken(), null))
                        .isInstanceOfSatisfying(BusinessException.class,
                                error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.ACCESS_DENIED)));
                // Verify both requests reached the real PostgreSQL lifecycle fence before commit.
                await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(jdbc.queryForObject(
                        "SELECT count(*) FROM pg_locks WHERE locktype='advisory' AND NOT granted", Integer.class))
                        .isGreaterThanOrEqualTo(2));
                assertChangingDenial(oldJwt);
            } finally {
                commit.countDown();
            }
            mutation.get(10, TimeUnit.SECONDS);
            relogin.get(10, TimeUnit.SECONDS);
            rotation.get(10, TimeUnit.SECONDS);
        }
        assertThat(refresh.findActiveUserId(login.refreshToken())).isEmpty();
        assertWithdrawnAndDenied(oldJwt);
    }

    @Test
    void restartDuringOpenWithdrawalCannotColdLoadPrecommitActive() throws Exception {
        User user = activeUser();
        Jwt oldJwt = oldJwt(user.getId());
        warm(oldJwt);
        CountDownLatch preblocked = new CountDownLatch(1);
        CountDownLatch commit = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newSingleThreadExecutor()) {
            Future<?> mutation = pool.submit(() -> tx.executeWithoutResult(status -> {
                assertThat(withdrawal.withdraw(user.getId()).allowed()).isTrue();
                preblocked.countDown();
                awaitLatch(commit);
            }));
            try {
                awaitLatch(preblocked);
                assertThat(dbStatus(user.getId())).isEqualTo(UserStatus.ACTIVE);
                assertThat(REDIS.execInContainer("redis-cli", "SHUTDOWN", "NOSAVE").getExitCode()).isZero();
                assertThat(REDIS.execInContainer("redis-server", "--appendonly", "yes", "--appendfsync", "always",
                        "--daemonize", "yes").getExitCode()).isZero();
                await().atMost(Duration.ofSeconds(15)).ignoreExceptions()
                        .until(() -> "PONG".equals(redis.sync().ping()));
                // AOF retains the previous boot's key, but its generation is unusable.
                assertThat(redis.sync().exists("bukae:auth:state:" + user.getId())).isEqualTo(1L);
                assertThat(store.read(user.getId()).phase()).isEqualTo(AuthStateStore.Phase.MISSING);
                assertThatThrownBy(() -> validator.validate(oldJwt))
                        .isInstanceOfSatisfying(OAuth2AuthenticationException.class,
                                error -> assertThat(error.getError().getErrorCode()).isEqualTo("temporarily_unavailable"))
                        .hasCauseInstanceOf(AuthStateUnavailableException.class);
                assertThat(store.read(user.getId()).phase()).isEqualTo(AuthStateStore.Phase.MISSING);
            } finally {
                commit.countDown();
            }
            mutation.get(10, TimeUnit.SECONDS);
        }
        assertThat(dbStatus(user.getId())).isEqualTo(UserStatus.WITHDRAWN);
        // A restarted store is rebuilt on demand from the committed database, not old AOF state.
        assertThat(validator.validate(oldJwt).hasErrors()).isTrue();
        assertThat(store.read(user.getId()).phase()).isEqualTo(AuthStateStore.Phase.READY);
        assertThat(store.read(user.getId()).status()).isEqualTo("WITHDRAWN");
    }

    private User activeUser() {
        return tx.execute(status -> {
            User user = users.saveAndFlush(User.builder().email("auth-withdraw-" + UUID.randomUUID() + "@test.local")
                    .name("Auth Withdrawal").provider("google").providerId(UUID.randomUUID().toString()).build());
            user.getRoles().size();
            return user;
        });
    }

    private Jwt oldJwt(UUID userId) {
        return Jwt.withTokenValue("previous-access-token").header("alg", "HS256")
                .subject(userId.toString()).issuedAt(Instant.now().minusSeconds(60))
                .expiresAt(Instant.now().plusSeconds(3600)).build();
    }

    private void warm(Jwt jwt) {
        assertThat(coordinator.enabled()).isTrue();
        assertThat(validator.validate(jwt).hasErrors()).isFalse();
        assertThat(store.read(UUID.fromString(jwt.getSubject())).status()).isEqualTo("ACTIVE");
    }

    private void assertChangingDenial(Jwt jwt) {
        assertThat(store.read(UUID.fromString(jwt.getSubject())).phase()).isEqualTo(AuthStateStore.Phase.CHANGING);
        assertThatThrownBy(() -> validator.validate(jwt))
                .isInstanceOfSatisfying(OAuth2AuthenticationException.class,
                        error -> assertThat(error.getError().getErrorCode()).isEqualTo("temporarily_unavailable"))
                .hasCauseInstanceOf(AuthStateUnavailableException.class);
    }

    private void assertWithdrawnAndDenied(Jwt jwt) {
        UUID userId = UUID.fromString(jwt.getSubject());
        assertThat(dbStatus(userId)).isEqualTo(UserStatus.WITHDRAWN);
        assertChangingDenial(jwt);
        coordinator.reconcilePending();
        AuthStateStore.Snapshot current = store.read(userId);
        assertThat(current.phase()).isEqualTo(AuthStateStore.Phase.READY);
        assertThat(current.status()).isEqualTo("WITHDRAWN");
        assertThat(current.revokedAt()).isNotNull();
        assertThat(validator.validate(jwt).getErrors()).extracting("errorCode").containsExactly("invalid_token");
    }

    private UserStatus dbStatus(UUID userId) {
        return users.findById(userId).orElseThrow().getStatus();
    }

    private static void awaitLatch(CountDownLatch latch) {
        try {
            assertThat(latch.await(20, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Interrupted waiting for withdrawal transaction", exception);
        }
    }
}
