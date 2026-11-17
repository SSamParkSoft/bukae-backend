package com.java.bukae.security.authstate;

import com.java.bukae.config.JpaConfig;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import io.lettuce.core.RedisClient;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@Tag("postgres")
@DataJpaTest
@ActiveProfiles("test")
@Testcontainers
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaConfig.class, AccountLifecycleFence.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class AuthStateCoordinatorPostgresTest {
    @Container static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");
    @Container static final GenericContainer<?> REDIS = new GenericContainer<>("redis@sha256:da23c2478319ceb4903857d77a2fd7aa5137d9e9d4c8165dafbacedac6403e95").withExposedPorts(6379);
    @DynamicPropertySource static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", POSTGRES::getDriverClassName);
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create");
        registry.add("spring.flyway.enabled", () -> "false");
    }
    @Autowired UserRepository users;
    @Autowired JpaTransactionManager manager;
    @Autowired AccountLifecycleFence fence;
    RedisClient client;
    io.lettuce.core.api.StatefulRedisConnection<String, String> connection;
    AuthStateStore store;
    AuthStateCoordinator coordinator;
    TransactionTemplate tx;
    UUID userId;

    @BeforeEach void setup() {
        client = RedisClient.create("redis://" + REDIS.getHost() + ":" + REDIS.getMappedPort(6379));
        connection = client.connect();
        connection.sync().flushdb();
        store = new RedisAuthStateStore(connection.sync(), Duration.ofMinutes(5));
        coordinator = coordinator(store, users, 1);
        tx = new TransactionTemplate(manager);
        userId = tx.execute(status -> users.saveAndFlush(User.builder().email(UUID.randomUUID()+"@test.invalid")
                .name("test").provider("google").providerId(UUID.randomUUID().toString()).build()).getId());
    }
    @AfterEach void close() { connection.close(); client.shutdown(); }
    AuthStateCoordinator coordinator(AuthStateStore value, UserRepository repository, int permits) {
        var beans = new StaticListableBeanFactory(); beans.addBean("store", value);
        return new AuthStateCoordinator(true, beans.getBeanProvider(AuthStateStore.class), repository, fence, manager, permits);
    }

    @Test void coldProjectionThenWarmHitNeverAcquiresDbOrRechecksRepository() {
        UserRepository counted = mock(UserRepository.class, org.mockito.AdditionalAnswers.delegatesTo(users));
        var subject = coordinator(store, counted, 1);
        assertThat(subject.read(userId).status()).isEqualTo("ACTIVE");
        clearInvocations(counted);
        assertThat(subject.read(userId).status()).isEqualTo("ACTIVE");
        verifyNoInteractions(counted);
        var transactions = mock(org.springframework.transaction.PlatformTransactionManager.class);
        var beans = new StaticListableBeanFactory(); beans.addBean("store", store);
        var warmOnly = new AuthStateCoordinator(true, beans.getBeanProvider(AuthStateStore.class), counted, fence, transactions, 1);
        assertThat(warmOnly.read(userId).status()).isEqualTo("ACTIVE");
        verifyNoInteractions(transactions, counted);
        assertThat(subject.read(UUID.randomUUID()).status()).isEqualTo("NOT_FOUND");
    }

    @Test void rollbackLeavesChangingThenFreshReconciliationRestoresActive() {
        assertThat(coordinator.read(userId).status()).isEqualTo("ACTIVE");
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            fence.lock(userId); coordinator.preBlock(userId);
            users.findById(userId).orElseThrow().banUser();
            users.flush();
            throw new IllegalStateException("rollback");
        })).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> coordinator.read(userId)).isInstanceOf(AuthStateUnavailableException.class);
        coordinator.reconcilePending();
        assertThat(coordinator.read(userId).status()).isEqualTo("ACTIVE");
    }

    @Test void commitBlocksAllNewAccessAndDelayedPublicationCannotResurrect() {
        var stale = store.begin(userId);
        tx.executeWithoutResult(status -> {
            fence.lock(userId); coordinator.preBlock(userId);
            users.findById(userId).orElseThrow().banUser(); users.flush();
        });
        assertThat(store.publish(userId, stale, "ACTIVE", null)).isFalse();
        assertThatThrownBy(() -> coordinator.read(userId)).isInstanceOf(AuthStateUnavailableException.class);
        coordinator.reconcilePending();
        assertThat(coordinator.read(userId).status()).isEqualTo("BANNED");
    }

    @Test void heldMutationFenceFailsColdAdmissionPromptlyAndOtherColdRequestsCannotPileUp() throws Exception {
        var held = new CountDownLatch(1); var release = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var mutation = executor.submit(() -> tx.executeWithoutResult(status -> {
                fence.lock(userId); held.countDown();
                try { if (!release.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("timeout"); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IllegalStateException(e); }
            }));
            assertThat(held.await(5, TimeUnit.SECONDS)).isTrue();
            try {
                var access = executor.submit(() -> assertThatThrownBy(() -> coordinator.read(userId))
                        .isInstanceOf(AuthStateUnavailableException.class));
                access.get(2, TimeUnit.SECONDS);
            } finally { release.countDown(); }
            mutation.get(5, TimeUnit.SECONDS);
        }
        assertThat(coordinator.read(userId).status()).isEqualTo("ACTIVE");
    }

    @Test void boundedAdmissionRejectsFollowerBeforeOpeningAnotherTransaction() throws Exception {
        var entered = new CountDownLatch(1); var release = new CountDownLatch(1);
        UserRepository observed = mock(UserRepository.class, org.mockito.AdditionalAnswers.delegatesTo(users));
        doAnswer(invocation -> {
            entered.countDown();
            if (!release.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("timeout");
            return users.findAccessState(userId);
        }).when(observed).findAccessState(userId);
        var limited = coordinator(store, observed, 1);
        try (var executor = Executors.newSingleThreadExecutor()) {
            var first = executor.submit(() -> limited.read(userId));
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
            try {
                assertThatThrownBy(() -> limited.read(UUID.randomUUID()))
                        .isInstanceOf(AuthStateUnavailableException.class);
                verify(observed, times(1)).findAccessState(any());
            } finally { release.countDown(); }
            assertThat(first.get(5, TimeUnit.SECONDS).status()).isEqualTo("ACTIVE");
        }
    }

    @Test void publishOutageKeepsChangingAndLateTimedOutCommandCannotResurrect() {
        AuthStateStore failing = spy(store);
        var delayed = new java.util.concurrent.atomic.AtomicReference<AuthStateStore.Guard>();
        doAnswer(invocation -> {
            delayed.set(invocation.getArgument(1));
            // Simulate an ambiguous transport timeout; deliver the captured real Lua command later.
            throw new AuthStateUnavailableException("publish timeout");
        }).when(failing).publish(any(), any(), any(), any());
        assertThatThrownBy(() -> coordinator(failing, users, 1).read(userId))
                .isInstanceOf(AuthStateUnavailableException.class);
        assertThat(store.read(userId).phase()).isEqualTo(AuthStateStore.Phase.CHANGING);
        tx.executeWithoutResult(status -> {
            fence.lock(userId); coordinator.preBlock(userId);
            users.findById(userId).orElseThrow().banUser(); users.flush();
        });
        coordinator.reconcilePending();
        assertThat(store.publish(userId, delayed.get(), "ACTIVE", null)).isFalse();
        assertThat(coordinator.read(userId).status()).isEqualTo("BANNED");
    }
}
