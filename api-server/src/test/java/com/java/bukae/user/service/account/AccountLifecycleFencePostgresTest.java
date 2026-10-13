package com.java.bukae.user.service.account;

import com.java.bukae.config.JpaConfig;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.repository.account.UserRepository;
import jakarta.persistence.EntityManager;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("postgres")
@DataJpaTest
@ActiveProfiles("test")
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaConfig.class, AccountLifecycleFence.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class AccountLifecycleFencePostgresTest {
    @Container static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");
    @DynamicPropertySource static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", POSTGRES::getDriverClassName);
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create");
        registry.add("spring.flyway.enabled", () -> "false");
        registry.add("spring.jpa.properties.hibernate.session_factory.statement_inspector", () -> SqlCounter.class.getName());
    }
    public static class SqlCounter implements StatementInspector {
        static final AtomicInteger advisory = new AtomicInteger(), rowLocks = new AtomicInteger();
        public String inspect(String sql) {
            if (sql.contains("pg_advisory_xact_lock")) advisory.incrementAndGet();
            if (sql.toLowerCase().contains("for no key update") || sql.toLowerCase().contains("for update")) rowLocks.incrementAndGet();
            return sql;
        }
    }
    @Autowired AccountLifecycleFence fence;
    @Autowired JpaTransactionManager manager;
    @Autowired UserRepository users;
    @Autowired EntityManager entityManager;
    @Autowired JdbcTemplate jdbc;
    @Autowired javax.sql.DataSource dataSource;
    private TransactionTemplate tx;
    @BeforeEach void setUp() {
        tx = new TransactionTemplate(manager);
        SqlCounter.advisory.set(0); SqlCounter.rowLocks.set(0);
    }
    @Test void publicAdmissionReleasesConnectionDuringBusyBackoffAndFollowersUseNoConnection() throws Exception {
        UUID user = UUID.randomUUID();
        var held = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        var retriedBusy = new java.util.concurrent.CountDownLatch(2);
        AccountLifecycleFence observedFence = org.mockito.Mockito.spy(fence);
        org.mockito.Mockito.doAnswer(invocation -> {
            boolean acquired = (boolean) invocation.callRealMethod();
            if (!acquired) retriedBusy.countDown();
            return acquired;
        }).when(observedFence).tryLock(user);
        var coordinator = new com.java.bukae.project.admission.PublicAdmissionCoordinator(
                new com.fasterxml.jackson.databind.ObjectMapper(), manager, observedFence);
        var pool = dataSource.unwrap(com.zaxxer.hikari.HikariDataSource.class).getHikariPoolMXBean();
        AtomicInteger admissionWrites = new AtomicInteger();
        try (var executor = java.util.concurrent.Executors.newFixedThreadPool(3)) {
            var holder = executor.submit(() -> tx.executeWithoutResult(status -> {
                fence.lock(user);
                held.countDown();
                try {
                    if (!release.await(5, java.util.concurrent.TimeUnit.SECONDS)) throw new IllegalStateException("release timeout");
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt(); throw new IllegalStateException(exception);
                }
            }));
            assertThat(held.await(2, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            try {
                var owner = executor.submit(() -> coordinator.admit(user, "REFERENCE_ANALYSIS", "key", "body", admissionWrites::incrementAndGet));
                assertThat(retriedBusy.await(2, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
                var followerThread = new java.util.concurrent.atomic.AtomicReference<Thread>();
                var follower = executor.submit(() -> {
                    followerThread.set(Thread.currentThread());
                    return coordinator.admit(user, "REFERENCE_ANALYSIS", "key", "body", admissionWrites::incrementAndGet);
                });
                long followerDeadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(1);
                while ((followerThread.get() == null || followerThread.get().getState() != Thread.State.TIMED_WAITING)
                        && System.nanoTime() < followerDeadline) Thread.sleep(1);
                assertThat(followerThread.get().getState()).isEqualTo(Thread.State.TIMED_WAITING);
                // The only borrowed connection belongs to the independently held account fence.
                long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(150);
                while (pool.getActiveConnections() > 1 && System.nanoTime() < deadline) Thread.sleep(1);
                assertThat(pool.getActiveConnections()).isEqualTo(1);
                assertThat(admissionWrites.get()).isZero();
                release.countDown();
                assertThat(owner.get(2, java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(1);
                assertThat(follower.get(2, java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(1);
                assertThat(admissionWrites.get()).isEqualTo(1);
            } finally { release.countDown(); }
            holder.get(2, java.util.concurrent.TimeUnit.SECONDS);
        }
        assertThat(pool.getActiveConnections()).isZero();
    }

    @Test void tryLockReturnsBusyWithoutBlockingAndUsesSameExclusiveAccountFence() throws Exception {
        UUID user = UUID.randomUUID();
        var held = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        try (var executor = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            var owner = executor.submit(() -> tx.executeWithoutResult(status -> {
                fence.lock(user);
                held.countDown();
                try {
                    if (!release.await(5, java.util.concurrent.TimeUnit.SECONDS)) throw new IllegalStateException("release timeout");
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(exception);
                }
            }));
            assertThat(held.await(2, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            try {
                tx.executeWithoutResult(status -> {
                    assertThat(fence.tryLock(user)).isFalse();
                    assertThat(physicalLocks()).isZero();
                    // A distinct account is still admitted while this account is busy.
                    assertThat(fence.tryLock(UUID.randomUUID())).isTrue();
                    status.setRollbackOnly();
                });
            } finally { release.countDown(); }
            owner.get(2, java.util.concurrent.TimeUnit.SECONDS);
            tx.executeWithoutResult(status -> {
                assertThat(fence.tryLock(user)).isTrue();
                fence.lock(user);
                assertThat(physicalLocks()).isEqualTo(1);
            });
        }
    }

    @Test void tryLockSharesSavepointInvalidationAndAutoFlushWithBlockingFence() {
        UUID user = UUID.randomUUID();
        tx.executeWithoutResult(status -> {
            assertThat(fence.tryLock(user)).isTrue();
            User created = users.save(newUser());
            fence.lock(user);
            assertThat(jdbc.queryForObject("select count(*) from users where id = ?", Integer.class, created.getId())).isEqualTo(1);
            var session = entityManager.unwrap(org.hibernate.Session.class);
            var point = session.doReturningWork(connection -> connection.setSavepoint());
            TransactionSynchronizationManager.getSynchronizations().forEach(sync -> sync.savepoint(point));
            UUID afterPoint = UUID.randomUUID();
            assertThat(fence.tryLock(afterPoint)).isTrue();
            TransactionSynchronizationManager.getSynchronizations().forEach(sync -> sync.savepointRollback(point));
            session.doWork(connection -> connection.rollback(point));
            assertThat(physicalLocks()).isEqualTo(1);
            assertThat(fence.tryLock(afterPoint)).isTrue();
            assertThat(physicalLocks()).isEqualTo(2);
            session.doWork(connection -> connection.releaseSavepoint(point));
        });
    }

    @Test void sameTransactionReusesOnlySuccessfullyAcquiredSameUserLock() {
        UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        tx.executeWithoutResult(status -> {
            fence.lock(first); fence.lock(first); fence.lock(second);
            assertThat(SqlCounter.advisory.get()).isEqualTo(2);
            assertThat(physicalLocks()).isEqualTo(2);
        });
        tx.executeWithoutResult(status -> fence.lock(first));
        assertThat(SqlCounter.advisory.get()).isEqualTo(3);
    }
    @Test void failedAcquisitionIsNeverMemoized() {
        EntityManager failingOnce = org.mockito.Mockito.mock(EntityManager.class);
        org.mockito.Mockito.when(failingOnce.isJoinedToTransaction()).thenReturn(true);
        org.mockito.Mockito.when(failingOnce.getFlushMode()).thenReturn(jakarta.persistence.FlushModeType.AUTO);
        AtomicInteger attempts = new AtomicInteger();
        org.mockito.Mockito.when(failingOnce.createNativeQuery(org.mockito.ArgumentMatchers.anyString())).thenAnswer(invocation -> {
            if (attempts.incrementAndGet() == 1) throw new IllegalStateException("simulated query failure before SQL execution");
            return entityManager.createNativeQuery((String) invocation.getArgument(0));
        });
        AccountLifecycleFence failingFence = new AccountLifecycleFence(users);
        org.springframework.test.util.ReflectionTestUtils.setField(failingFence, "entityManager", failingOnce);
        tx.executeWithoutResult(status -> {
            UUID user = UUID.randomUUID();
            assertThatThrownBy(() -> failingFence.lock(user)).isInstanceOf(IllegalStateException.class);
            failingFence.lock(user); failingFence.lock(user);
            assertThat(physicalLocks()).isEqualTo(1);
        });
        assertThat(attempts.get()).isEqualTo(2);
        assertThat(SqlCounter.advisory.get()).isEqualTo(1);
    }
    @Test void rollbackDoesNotLeakAcquisitionIntoNextTransaction() {
        UUID user = UUID.randomUUID();
        tx.executeWithoutResult(status -> { fence.lock(user); status.setRollbackOnly(); });
        tx.executeWithoutResult(status -> { assertThat(physicalLocks()).isZero(); fence.lock(user); });
        assertThat(SqlCounter.advisory.get()).isEqualTo(2);
    }
    @Test void requiresNewHasSeparateMarkerAndOuterResumesItsOwnMarker() {
        UUID outerUser = UUID.randomUUID(), innerUser = UUID.randomUUID();
        TransactionTemplate inner = new TransactionTemplate(manager);
        inner.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        tx.executeWithoutResult(status -> {
            fence.lock(outerUser);
            inner.executeWithoutResult(innerStatus -> {
                fence.lock(innerUser); fence.lock(innerUser);
                assertThat(physicalLocks()).isEqualTo(1);
            });
            fence.lock(outerUser);
            assertThat(physicalLocks()).isEqualTo(1);
        });
        assertThat(SqlCounter.advisory.get()).isEqualTo(2);
    }
    @Test void savepointRollbackReacquiresLocksReleasedByPostgres() {
        UUID user = UUID.randomUUID();
        tx.executeWithoutResult(status -> {
            fence.lock(UUID.randomUUID());
            // The production JpaDialect rejects NESTED. Exercise PostgreSQL savepoints and
            // Spring 6.2 synchronization callbacks explicitly on the same JPA connection.
            var session = entityManager.unwrap(org.hibernate.Session.class);
            var savepoint = session.doReturningWork(connection -> connection.setSavepoint());
            TransactionSynchronizationManager.getSynchronizations().forEach(sync -> sync.savepoint(savepoint));
            fence.lock(user); fence.lock(user);
            assertThat(physicalLocks()).isEqualTo(2);
            TransactionSynchronizationManager.getSynchronizations().forEach(sync -> sync.savepointRollback(savepoint));
            session.doWork(connection -> connection.rollback(savepoint));
            assertThat(physicalLocks()).isEqualTo(1);
            fence.lock(user);
            assertThat(physicalLocks()).isEqualTo(2);
            session.doWork(connection -> connection.releaseSavepoint(savepoint));
        });
        assertThat(SqlCounter.advisory.get()).isEqualTo(3);
    }
    @Test void laterRollbackCallbackCannotMemoizeLockThatPhysicalRollbackReleases() {
        UUID user = UUID.randomUUID();
        tx.executeWithoutResult(status -> {
            fence.lock(UUID.randomUUID());
            var session = entityManager.unwrap(org.hibernate.Session.class);
            var savepoint = session.doReturningWork(connection -> connection.setSavepoint());
            TransactionSynchronizationManager.getSynchronizations().forEach(sync -> sync.savepoint(savepoint));
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void savepointRollback(Object point) { fence.lock(user); }
            });
            TransactionSynchronizationManager.getSynchronizations().forEach(sync -> sync.savepointRollback(savepoint));
            assertThat(physicalLocks()).isEqualTo(2);
            session.doWork(connection -> connection.rollback(savepoint));
            assertThat(physicalLocks()).isEqualTo(1);
            fence.lock(user);
            assertThat(physicalLocks()).isEqualTo(2);
            session.doWork(connection -> connection.releaseSavepoint(savepoint));
        });
        assertThat(SqlCounter.advisory.get()).isEqualTo(3);
    }
    @Test void afterCommitDoesNotReuseStaleMarker() {
        UUID user = UUID.randomUUID();
        tx.executeWithoutResult(status -> {
            fence.lock(user);
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { fence.lock(user); }
            });
        });
        assertThat(SqlCounter.advisory.get()).isEqualTo(2);
    }
    @Test void firstAcquisitionAfterCommitCannotCreateReusableMarker() {
        UUID user = UUID.randomUUID();
        tx.executeWithoutResult(status -> TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() { fence.lock(user); fence.lock(user); }
        }));
        assertThat(SqlCounter.advisory.get()).isEqualTo(2);
    }
    @Test void duplicateLockPreservesNativeQueryAutoFlushVisibility() {
        tx.executeWithoutResult(status -> {
            UUID user = UUID.randomUUID(); fence.lock(user);
            User created = users.save(newUser()); fence.lock(user);
            assertThat(jdbc.queryForObject("select count(*) from users where id = ?", Integer.class, created.getId())).isEqualTo(1);
        });
        assertThat(SqlCounter.advisory.get()).isEqualTo(1);
    }
    @Test void activeChecksAndRowLocksRemainOnEveryCall() {
        UUID user = tx.execute(status -> users.saveAndFlush(newUser()).getId());
        tx.executeWithoutResult(status -> {
            fence.lockActive(user); fence.lockActive(user);
            assertThat(SqlCounter.rowLocks.get()).isEqualTo(2);
            users.findById(user).orElseThrow().banUser();
            assertThatThrownBy(() -> fence.requireActiveForAccountMutation(user)).isInstanceOf(BusinessException.class);
            assertThatThrownBy(() -> fence.lockActive(user)).isInstanceOf(BusinessException.class);
        });
        assertThat(SqlCounter.advisory.get()).isEqualTo(1);
    }
    @Test void missingActualTransactionFlagKeepsOriginalQueryBehavior() {
        tx.executeWithoutResult(status -> {
            TransactionSynchronizationManager.setActualTransactionActive(false);
            try { UUID user = UUID.randomUUID(); fence.lock(user); fence.lock(user); }
            finally { TransactionSynchronizationManager.setActualTransactionActive(true); }
        });
        assertThat(SqlCounter.advisory.get()).isEqualTo(2);
    }
    @Test void missingSynchronizationKeepsOriginalQueryBehavior() {
        tx.executeWithoutResult(status -> {
            var synchronizations = TransactionSynchronizationManager.getSynchronizations();
            TransactionSynchronizationManager.clearSynchronization();
            try { UUID user = UUID.randomUUID(); fence.lock(user); fence.lock(user); }
            finally {
                TransactionSynchronizationManager.initSynchronization();
                synchronizations.forEach(TransactionSynchronizationManager::registerSynchronization);
            }
        });
        assertThat(SqlCounter.advisory.get()).isEqualTo(2);
    }
    private int physicalLocks() {
        return jdbc.queryForObject("select count(*) from pg_locks where pid = pg_backend_pid() and locktype = 'advisory' and granted", Integer.class);
    }
    private User newUser() {
        return User.builder().email(UUID.randomUUID() + "@test.local").name("Fence Test")
                .provider("google").providerId(UUID.randomUUID().toString()).build();
    }
}
