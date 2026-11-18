package com.java.bukae.feedback;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.lettuce.core.KillArgs;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.ScoredValue;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.api.sync.RedisCommands;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

@Tag("postgres")
@Testcontainers
class FeedbackQueueRedisTest {

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>(
            "redis@sha256:da23c2478319ceb4903857d77a2fd7aa5137d9e9d4c8165dafbacedac6403e95")
            .withExposedPorts(6379)
            .withCommand("redis-server", "--appendonly", "yes", "--appendfsync", "always",
                    "--maxmemory", "64mb", "--maxmemory-policy", "noeviction");

    private static final String USER = "bukae_feedback";
    private static final String PASSWORD = "feedback-test-only";
    private static final String PREFIX = "bukae:feedback:v1:";
    private final ObjectMapper json = new ObjectMapper().findAndRegisterModules();
    private RedisClient adminClient;
    private StatefulRedisConnection<String, String> adminConnection;
    private FeedbackRedisConfiguration.Connection connection;
    private FeedbackQueue queue;

    @BeforeEach
    void connectUsingProductionClient() throws Exception {
        adminClient = RedisClient.create(RedisURI.Builder.redis(REDIS.getHost(), REDIS.getMappedPort(6379))
                .withTimeout(Duration.ofSeconds(2)).build());
        adminConnection = adminClient.connect();
        admin().flushdb();
        var permissions = new ArrayList<>(List.of("redis-cli", "ACL", "SETUSER", USER, "reset", "on",
                ">" + PASSWORD, "~" + PREFIX + "*"));
        permissions.addAll(List.of("+hello", "+ping", "+client|setinfo", "+eval", "+info|memory",
                "+info|persistence", "+waitaof", "+hget", "+hset", "+hdel", "+hpexpire", "+zscore",
                "+zcard", "+zpopmin", "+zadd", "+zremrangebyscore", "+get", "+set", "+del", "+pexpire", "+time", "+xadd",
                "+xlen", "+xgroup|create", "+xreadgroup", "+xautoclaim", "+xpending", "+xrange", "+xackdel", "+xdel"));
        var result = REDIS.execInContainer(permissions.toArray(String[]::new));
        assertThat(result.getStdout()).isEqualTo("OK\n");
        connection = new FeedbackRedisConfiguration().feedbackRedisConnection(
                REDIS.getHost(), REDIS.getMappedPort(6379), USER, PASSWORD, false);
        queue = new FeedbackQueue(connection::commands, json);
    }

    @AfterEach
    void close() {
        try (var client = adminClient; var admin = adminConnection; var feedback = connection) {
            // Close connections before their owners.
        }
    }

    @Test
    void admissionStaysOffUnlessBothFlagsAndScopedCredentialArePresent() {
        var context = new ApplicationContextRunner().withUserConfiguration(FeedbackRedisConfiguration.class);
        context.withPropertyValues("app.feedback.enabled=true", "app.feedback.redis.username=" + USER,
                        "app.feedback.redis.password=" + PASSWORD)
                .run(application -> assertThat(application).doesNotHaveBean(FeedbackQueue.class));
        context.withPropertyValues("app.feedback.enabled=true", "app.auth-state.enabled=true")
                .run(application -> assertThat(application).doesNotHaveBean(FeedbackQueue.class));
    }

    @Test
    void exactAclAndProductionConnectionRecoverFromSocketLoss() {
        var draft = entry("same draft");
        queue.accept(draft);
        assertThatThrownBy(() -> connection.commands().get("bukae:auth:state:unrelated"))
                .hasMessageContaining("NOPERM");
        assertThat(admin().clientKill(KillArgs.Builder.user(USER))).isEqualTo(1);

        // Reuse the production connection owner. The new physical channel must obtain
        // its own durable write offset even for an exact retry.
        await().atMost(Duration.ofSeconds(8)).ignoreExceptions().untilAsserted(() -> queue.accept(draft));
        assertThat(admin().xlen(FeedbackQueue.STREAM)).isEqualTo(1);
        var changed = new FeedbackEntry(draft.userId(), draft.requestKey(), draft.category(), draft.areas(),
                "different", draft.sourcePage(), Instant.now());
        assertStatus(409, changed);
    }

    @Test
    void fullQueueRefusesNewWorkButRetainsPendingReplayAndConflict() {
        var draft = entry("retained draft");
        queue.accept(draft);
        for (int i = 1; i < 512; i++) {
            admin().xadd(FeedbackQueue.STREAM, Map.of("payload", "fixture"));
        }
        assertStatus(503, entry("overflow"));
        queue.accept(draft);
        assertThat(admin().xlen(FeedbackQueue.STREAM)).isEqualTo(512);
        assertThat(admin().hlen(PREFIX + "pending")).isEqualTo(1);
    }

    @Test
    void appendOnlyOffPreventsMutationAnd503DoesNotAcknowledge() {
        admin().configSet("appendonly", "no");
        try {
            assertStatus(503, entry("must not enqueue"));
            assertThat(admin().xlen(FeedbackQueue.STREAM)).isZero();
            assertThat(admin().exists(PREFIX + "pending", PREFIX + "barrier")).isZero();
        } finally {
            admin().configSet("appendonly", "yes");
            await().atMost(Duration.ofSeconds(10)).until(() ->
                    admin().info("persistence").contains("aof_rewrite_in_progress:0"));
        }
    }

    @Test
    void poisonIsPreservedAndFullQuarantineLeavesAdditionalPoisonPending() {
        FeedbackWriter writer = mock(FeedbackWriter.class);
        var worker = new FeedbackWorker(queue, writer, Clock.systemUTC(), Duration.ofSeconds(30));
        var incomplete = "{\"category\":\"BUG\",\"areas\":[\"REFERENCE\"]}";
        admin().xadd(FeedbackQueue.STREAM, Map.of("payload", incomplete));
        worker.runOnce();
        assertThat(admin().xlen(FeedbackQueue.STREAM)).isZero();
        assertThat(admin().xread(io.lettuce.core.XReadArgs.StreamOffset.from(FeedbackQueue.QUARANTINE, "0-0")))
                .singleElement().satisfies(message -> assertThat(message.getBody())
                        .containsEntry("payload", incomplete).containsEntry("reason", "MALFORMED"));

        for (int i = 1; i < 64; i++) {
            admin().xadd(FeedbackQueue.QUARANTINE, Map.of("payload", "fixture"));
        }
        admin().xadd(FeedbackQueue.STREAM, Map.of("payload", incomplete));
        var valid = entry("still persisted");
        queue.accept(valid);
        worker.runOnce();

        assertThat(admin().xlen(FeedbackQueue.QUARANTINE)).isEqualTo(64);
        assertThat(admin().xlen(FeedbackQueue.STREAM)).isEqualTo(1);
        assertThat(admin().xpending(FeedbackQueue.STREAM, FeedbackQueue.GROUP).getCount()).isEqualTo(1);
        verify(writer).persist(valid);
        verifyNoMoreInteractions(writer);
    }

    @Test
    void cleanupPreservesOtherOwnersAndRetriesWhenAuthoritativeLookupFails() {
        var withdrawn = entry("withdrawal fixture");
        var active = entry("active fixture");
        var writer = mock(FeedbackWriter.class);
        doThrow(new FeedbackWriter.PayloadConflictException()).when(writer).persist(withdrawn);
        doThrow(new FeedbackWriter.PayloadConflictException()).when(writer).persist(active);
        queue.accept(withdrawn);
        queue.accept(active);
        new FeedbackWorker(queue, writer).runOnce();
        assertThat(admin().xlen(FeedbackQueue.QUARANTINE)).isEqualTo(2);

        var owners = Set.of(withdrawn.userId(), active.userId());
        when(writer.withdrawnOrMissing(owners))
                .thenThrow(new IllegalStateException("DB unavailable"))
                .thenReturn(Set.of(withdrawn.userId()));
        var clock = mock(Clock.class);
        var now = Instant.now();
        when(clock.instant()).thenReturn(now);
        var worker = new FeedbackWorker(queue, writer, clock, Duration.ofSeconds(1));
        worker.runOnce();
        assertThat(admin().xlen(FeedbackQueue.QUARANTINE)).isEqualTo(2);

        worker.runOnce();
        assertThat(admin().xlen(FeedbackQueue.QUARANTINE)).isEqualTo(2);

        when(clock.instant()).thenReturn(now.plusSeconds(31));
        worker.runOnce();
        assertThat(admin().xread(io.lettuce.core.XReadArgs.StreamOffset.from(FeedbackQueue.QUARANTINE, "0-0")))
                .singleElement().satisfies(message -> assertThat(message.getBody())
                        .containsEntry("owner", active.userId().toString()));
    }

    @Test
    void completingAtReceiptCapacityEvictsOldestAndLeavesFiniteReceiptTtl() throws Exception {
        var age = PREFIX + "completed-age";
        var completed = PREFIX + "completed";
        admin().hset(completed, "oldest", "digest");
        var ages = new ArrayList<ScoredValue<String>>();
        long recent = Instant.now().minus(Duration.ofHours(1)).toEpochMilli();
        for (int i = 0; i < 4096; i++) {
            ages.add(ScoredValue.just(recent + i, i == 0 ? "oldest" : "fixture-" + i));
        }
        ages.add(ScoredValue.just(1, "expired-fixture"));
        @SuppressWarnings("unchecked")
        ScoredValue<String>[] ageEntries = ages.toArray(ScoredValue[]::new);
        admin().zadd(age, ageEntries);

        var draft = entry("completion at capacity");
        queue.accept(draft);
        var id = admin().xread(io.lettuce.core.XReadArgs.StreamOffset.from(FeedbackQueue.STREAM, "0-0"))
                .getFirst().getBody().get("receipt");
        var writer = mock(FeedbackWriter.class);
        new FeedbackWorker(queue, writer).runOnce();

        assertThat(admin().zcard(age)).isEqualTo(4096);
        assertThat(admin().zscore(age, "expired-fixture")).isNull();
        assertThat(admin().pttl(age)).isPositive();
        assertThat(admin().hget(completed, "oldest")).isNull();
        assertThat(admin().hget(completed, id)).isNotBlank();
        var ttl = REDIS.execInContainer("redis-cli", "--raw", "HPTTL", completed, "FIELDS", "1", id);
        assertThat(Long.parseLong(ttl.getStdout().strip())).isBetween(
                Duration.ofDays(6).toMillis(), Duration.ofDays(7).toMillis());
        queue.accept(draft);
        assertThat(admin().xlen(FeedbackQueue.STREAM)).isZero();
    }

    private RedisCommands<String, String> admin() {
        return adminConnection.sync();
    }

    private FeedbackEntry entry(String message) {
        return new FeedbackEntry(UUID.randomUUID(), UUID.randomUUID(), "BUG", List.of("REFERENCE"), message,
                "HOME", Instant.now());
    }

    private void assertStatus(int status, FeedbackEntry entry) {
        assertThatThrownBy(() -> queue.accept(entry)).isInstanceOfSatisfying(ResponseStatusException.class,
                failure -> assertThat(failure.getStatusCode().value()).isEqualTo(status));
    }
}
