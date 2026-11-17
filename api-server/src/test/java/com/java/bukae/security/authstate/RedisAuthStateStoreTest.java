package com.java.bukae.security.authstate;

import io.lettuce.core.ClientOptions;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.api.StatefulRedisConnection;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

/** Real Redis scripts, persistence, ACL and write rejection are part of the security contract. */
@Tag("postgres")
@Testcontainers
class RedisAuthStateStoreTest {
    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse(
            "redis@sha256:da23c2478319ceb4903857d77a2fd7aa5137d9e9d4c8165dafbacedac6403e95"))
            .withExposedPorts(6379)
            // Keep the container/port binding stable while restarting the actual Redis process.
            .withCommand("sh", "-c", "redis-server --requirepass auth-state-test --appendonly yes "
                    + "--appendfsync always --daemonize yes && exec tail -f /dev/null");

    RedisClient client;
    StatefulRedisConnection<String, String> connection;
    RedisAuthStateStore store;

    @Test
    void configurationStaysOffByDefaultAndEnabledUnavailableRedisFailsAtUse() {
        var context = new ApplicationContextRunner().withUserConfiguration(AuthStateRedisConfiguration.class);
        context.run(application -> {
            assertThat(application).doesNotHaveBean(AuthStateStore.class);
            assertThat(application).doesNotHaveBean(RedisClient.class);
        });
        context.withPropertyValues("app.auth-state.enabled=true", "app.auth-state.redis.host=127.0.0.1",
                "app.auth-state.redis.port=1", "app.auth-state.redis.command-timeout=100ms")
                .run(application -> {
                    assertThat(application).hasNotFailed();
                    AuthStateStore enabled = application.getBean(AuthStateStore.class);
                    assertThatThrownBy(() -> enabled.read(UUID.randomUUID())).isInstanceOf(AuthStateUnavailableException.class);
                });
    }

    @BeforeEach
    void connect() {
        client = client(true);
        connection = client.connect();
        connection.sync().configSet("maxmemory", "0");
        connection.sync().flushdb();
        store = new RedisAuthStateStore(connection.sync(), Duration.ofMinutes(5));
    }

    @AfterEach
    void close() {
        if (connection != null) connection.close();
        if (client != null) client.shutdown();
    }

    @Test
    void guardedPublicationPreservesExactCutoffAndNeverExtendsHitTtl() {
        UUID user = UUID.randomUUID();
        assertThat(store.read(user).phase()).isEqualTo(AuthStateStore.Phase.MISSING);
        var guard = store.begin(user);
        assertThat(store.read(user).phase()).isEqualTo(AuthStateStore.Phase.CHANGING);
        assertThat(connection.sync().pttl(RedisAuthStateStore.PREFIX + user)).isEqualTo(-1);
        Instant cutoff = Instant.parse("2026-11-17T01:02:03.123456789Z");
        assertThat(store.publish(user, guard, "ACTIVE", cutoff)).isTrue();
        long ttl = connection.sync().pttl(RedisAuthStateStore.PREFIX + user);
        assertThat(store.read(user)).isEqualTo(new AuthStateStore.Snapshot(AuthStateStore.Phase.READY, "ACTIVE", cutoff));
        assertThat(connection.sync().pttl(RedisAuthStateStore.PREFIX + user)).isLessThanOrEqualTo(ttl);
        assertThat(store.publish(user, guard, "ACTIVE", null)).isFalse();
    }

    @Test
    void supersededOrDeletedGuardCannotResurrectActiveAfterWithdrawal() {
        UUID user = UUID.randomUUID();
        var delayed = store.begin(user);
        var withdrawal = store.begin(user);
        assertThat(store.publish(user, delayed, "ACTIVE", null)).isFalse();
        assertThat(store.publish(user, withdrawal, "WITHDRAWN", Instant.now())).isTrue();
        assertThat(store.publish(user, delayed, "ACTIVE", null)).isFalse();
        assertThat(store.read(user).status()).isEqualTo("WITHDRAWN");
        var deleted = store.begin(user);
        connection.sync().del(RedisAuthStateStore.PREFIX + user);
        assertThat(store.publish(user, deleted, "ACTIVE", null)).isFalse();
    }

    @Test
    void restartKeepsAofButRejectsItsOldActiveAndOldGuard() throws Exception {
        UUID user = UUID.randomUUID();
        UUID pending = UUID.randomUUID();
        var old = store.begin(user);
        assertThat(store.publish(user, old, "ACTIVE", null)).isTrue();
        var oldPending = store.begin(pending);
        connection.close();
        stopRedis();
        startRedis();
        await().atMost(Duration.ofSeconds(15)).ignoreExceptions().until(() -> {
            try (var probe = client.connect()) { return "PONG".equals(probe.sync().ping()); }
        });
        connection = client.connect();
        store = new RedisAuthStateStore(connection.sync(), Duration.ofMinutes(5));
        assertThat(connection.sync().hget(RedisAuthStateStore.PREFIX + user, "status")).isEqualTo("ACTIVE");
        assertThat(store.read(user).phase()).isEqualTo(AuthStateStore.Phase.MISSING);
        assertThat(store.read(pending).phase()).isEqualTo(AuthStateStore.Phase.MISSING);
        assertThat(connection.sync().exists(RedisAuthStateStore.PREFIX + pending)).isZero();
        assertThat(store.publish(pending, oldPending, "ACTIVE", null)).isFalse();
        var current = store.begin(user);
        assertThat(current.generation()).isNotEqualTo(old.generation());
        assertThat(store.publish(user, old, "ACTIVE", null)).isFalse();
        assertThat(store.publish(user, current, "BANNED", null)).isTrue();
    }

    @Test
    void boundedCursorEventuallyFindsAllPendingUsersAndIgnoresReadyUsers() {
        Set<UUID> pending = new HashSet<>();
        for (int i = 0; i < 25; i++) {
            UUID user = UUID.randomUUID();
            store.begin(user);
            pending.add(user);
        }
        UUID ready = UUID.randomUUID();
        store.publish(ready, store.begin(ready), "NOT_FOUND", null);
        connection.sync().set("feedback:unrelated", "preserve");
        Set<UUID> seen = new HashSet<>();
        for (int i = 0; i < 100 && seen.size() < pending.size(); i++) {
            var page = store.pendingUsers(3);
            assertThat(page).hasSizeLessThanOrEqualTo(3);
            seen.addAll(page);
        }
        assertThat(seen).isEqualTo(pending);
        assertThat(store.read(ready).status()).isEqualTo("NOT_FOUND");
        assertThat(connection.sync().get("feedback:unrelated")).isEqualTo("preserve");
    }

    @Test
    void actualNoauthAndOomWritesBecomeOperationalFailures() {
        try (var unauthenticated = client(false)) {
            // Lettuce may reject NOAUTH during its connection handshake, before the first EVAL.
            var noauthStore = new RedisAuthStateStore(() -> unauthenticated.connect().sync(), Duration.ofMinutes(5));
            assertThatThrownBy(() -> noauthStore.read(UUID.randomUUID())).isInstanceOf(AuthStateUnavailableException.class);
        }
        UUID user = UUID.randomUUID();
        var guard = store.begin(user);
        connection.sync().configSet("maxmemory", "1");
        try {
            assertThatThrownBy(() -> store.begin(UUID.randomUUID())).isInstanceOf(AuthStateUnavailableException.class);
            assertThatThrownBy(() -> store.publish(user, guard, "ACTIVE", null)).isInstanceOf(AuthStateUnavailableException.class);
        } finally {
            connection.sync().configSet("maxmemory", "0");
        }
        assertThat(store.read(user).phase()).isEqualTo(AuthStateStore.Phase.CHANGING);
    }

    @Test
    void actualUnavailableServerFailsClosed() throws Exception {
        stopRedis();
        try {
            assertThatThrownBy(() -> store.read(UUID.randomUUID())).isInstanceOf(AuthStateUnavailableException.class);
            assertThatThrownBy(() -> store.begin(UUID.randomUUID())).isInstanceOf(AuthStateUnavailableException.class);
        } finally {
            startRedis();
            await().atMost(Duration.ofSeconds(15)).ignoreExceptions().until(() -> {
                try (var probe = client.connect()) { return "PONG".equals(probe.sync().ping()); }
            });
        }
    }

    private static void stopRedis() throws Exception {
        assertThat(REDIS.execInContainer("redis-cli", "-a", "auth-state-test", "SHUTDOWN", "NOSAVE").getExitCode()).isZero();
    }

    private static void startRedis() throws Exception {
        assertThat(REDIS.execInContainer("redis-server", "--requirepass", "auth-state-test", "--appendonly", "yes",
                "--appendfsync", "always", "--daemonize", "yes").getExitCode()).isZero();
    }

    private static RedisClient client(boolean authenticated) {
        var uri = RedisURI.Builder.redis(REDIS.getHost(), REDIS.getMappedPort(6379)).withTimeout(Duration.ofMillis(500));
        if (authenticated) uri.withPassword("auth-state-test".toCharArray());
        RedisClient result = RedisClient.create(uri.build());
        result.setOptions(ClientOptions.builder().autoReconnect(false).requestQueueSize(16)
                .disconnectedBehavior(ClientOptions.DisconnectedBehavior.REJECT_COMMANDS).build());
        return result;
    }
}
