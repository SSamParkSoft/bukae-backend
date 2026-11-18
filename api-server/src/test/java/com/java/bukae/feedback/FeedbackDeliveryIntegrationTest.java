package com.java.bukae.feedback;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.config.SecurityConfig;
import com.java.bukae.security.authstate.AuthStateCoordinator;
import com.java.bukae.security.authstate.AuthStateStore;
import com.java.bukae.security.authstate.RedisAuthStateStore;
import com.java.bukae.security.jwt.JwtAuthenticationEntryPoint;
import com.java.bukae.security.jwt.UserAccessTokenValidator;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import io.lettuce.core.Limit;
import io.lettuce.core.Range;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.api.sync.RedisCommands;
import io.lettuce.core.models.stream.PendingMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationProvider;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.context.NullSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.File;
import java.io.IOException;
import java.net.URISyntaxException;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Tag("postgres")
@Testcontainers
class FeedbackDeliveryIntegrationTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>(
            "redis@sha256:da23c2478319ceb4903857d77a2fd7aa5137d9e9d4c8165dafbacedac6403e95")
            .withExposedPorts(6379)
            .withCommand("redis-server", "--appendonly", "yes", "--appendfsync", "always",
                    "--maxmemory", "64mb", "--maxmemory-policy", "noeviction");

    private static final String JWT_KEY = "jwt-test-secret-012345678901234567890";
    private static final String ISSUER = "https://issuer.example.test";
    private static final String AUDIENCE = "bukae-api";
    private static final String WORKER_LEASE = "bukae:feedback:v1:lease";

    private final ObjectMapper json = new ObjectMapper().findAndRegisterModules();
    private final UUID userId = UUID.randomUUID();
    private final AtomicInteger jdbcBorrows = new AtomicInteger();
    private RedisClient redisClient;
    private StatefulRedisConnection<String, String> redisConnection;
    private HikariDataSource pool;
    private JdbcTemplate jdbc;
    private JdbcTransactionManager transactions;
    private AnnotationConfigApplicationContext context;
    private FeedbackWriter writer;

    @BeforeAll
    static void installSchema() throws Exception {
        try (var connection = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
             var statement = connection.createStatement()) {
            statement.execute("CREATE TABLE public.users (id uuid PRIMARY KEY, status text, withdrawn_at timestamptz)");
            statement.execute(Files.readString(Path.of("../ops/database/2026-11-18-feedback-submissions.sql")));
        }
    }

    @BeforeEach
    void connect() {
        var redisUri = RedisURI.Builder.redis(REDIS.getHost(), REDIS.getMappedPort(6379))
                .withTimeout(Duration.ofSeconds(2)).build();
        redisClient = RedisClient.create(redisUri);
        redisConnection = redisClient.connect();
        redis().flushdb();

        var config = new HikariConfig();
        config.setJdbcUrl(POSTGRES.getJdbcUrl());
        config.setUsername(POSTGRES.getUsername());
        config.setPassword(POSTGRES.getPassword());
        config.setMaximumPoolSize(1);
        config.setConnectionTimeout(250);
        pool = new HikariDataSource(config) {
            @Override
            public Connection getConnection() throws SQLException {
                jdbcBorrows.incrementAndGet();
                return super.getConnection();
            }
        };
        jdbc = new JdbcTemplate(pool);
        transactions = new JdbcTransactionManager(pool);
        jdbc.update("INSERT INTO public.users (id, status) VALUES (?, 'ACTIVE')", userId);

        context = TransactionConfiguration.writerContext(jdbc, transactions);
        writer = context.getBean(FeedbackWriter.class);
    }

    @AfterEach
    void close() {
        try (var client = redisClient; var connection = redisConnection;
             var dataSource = pool; var application = context) {
            // Close the transaction proxy context before its pool, and the connection before its client.
        }
    }

    @Test
    void concurrentRedisClientsQueueOneItemPerDraftAndPersistEveryDistinctDraft() throws Exception {
        FeedbackEntry shared = entry("same draft");
        var drafts = List.of(shared, shared, shared, entry("first distinct"), entry("second distinct"));
        var barrier = new CyclicBarrier(drafts.size());
        try (var executor = Executors.newFixedThreadPool(drafts.size())) {
            List<Future<?>> admissions = new ArrayList<>();
            for (var draft : drafts) {
                admissions.add(executor.submit(() -> {
                    try (var connection = redisClient.connect()) {
                        var queue = new FeedbackQueue(connection::sync, json);
                        barrier.await(5, TimeUnit.SECONDS);
                        queue.accept(draft);
                    }
                    return null;
                }));
            }
            for (var admission : admissions) {
                admission.get(5, TimeUnit.SECONDS);
            }
        }
        assertThat(redis().xlen(FeedbackQueue.STREAM)).isEqualTo(3);
        assertThat(savedDrafts()).isEmpty();

        drainWith(worker(writer));

        assertThat(savedDrafts()).containsExactlyInAnyOrderElementsOf(
                drafts.stream().map(FeedbackEntry::requestKey).distinct().toList());
        assertThat(pool.getHikariPoolMXBean().getActiveConnections()).isZero();
    }

    @Test
    void warmAuthenticatedAdmissionSurvivesPoolExhaustionAndRestartBeforeCommit() throws Exception {
        var users = mock(UserRepository.class);
        var fence = mock(AccountLifecycleFence.class);
        var authStore = new RedisAuthStateStore(redis(), Duration.ofMinutes(5));
        assertThat(authStore.publish(userId, authStore.begin(userId), "ACTIVE", null)).isTrue();
        var beans = new StaticListableBeanFactory();
        beans.addBean("store", authStore);
        var coordinator = new AuthStateCoordinator(true, beans.getBeanProvider(AuthStateStore.class),
                users, fence, transactions, 1);
        beans.addBean("coordinator", coordinator);
        beans.addBean("feedbackQueue", queue());
        var validator = new UserAccessTokenValidator(users, beans.getBeanProvider(AuthStateCoordinator.class), true);
        MockMvc mvc = feedbackMvc(beans, validator);
        UUID requestKey = UUID.randomUUID();
        PendingMessage beforeRestart;

        // Occupy the only physical JDBC lease while the HTTP request and first delivery run.
        try (var held = pool.getConnection()) {
            assertThat(pool.getHikariPoolMXBean().getIdleConnections()).isZero();
            int borrowsBeforeAdmission = jdbcBorrows.get();
            mvc.perform(post("/api/v1/feedback")
                            .header("Authorization", "Bearer " + signedToken())
                            .header("X-Feedback-Owner-Id", userId.toString())
                            .header("Idempotency-Key", requestKey.toString())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"category":"BUG","areas":["REFERENCE"],"message":"pool exhausted","sourcePage":"HOME"}
                                    """))
                    .andExpect(status().isAccepted())
                    .andExpect(content().string(""));
            assertThat(jdbcBorrows.get()).isEqualTo(borrowsBeforeAdmission);
            verifyNoInteractions(users, fence);
            assertThat(redis().xlen(FeedbackQueue.STREAM)).isEqualTo(1);

            worker(writer).runOnce();

            assertThat(jdbcBorrows.get()).isEqualTo(borrowsBeforeAdmission + 1);
            beforeRestart = pendingDelivery();
            assertThat(beforeRestart.getRedeliveryCount()).isEqualTo(1);
            assertThat(redis().xlen(FeedbackQueue.STREAM)).isEqualTo(1);
            try (var statement = held.prepareStatement("SELECT count(*) FROM public.feedback_submissions WHERE user_id = ?")) {
                statement.setObject(1, userId);
                try (var rows = statement.executeQuery()) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getInt(1)).isZero();
                }
            }
            assertThat(pool.getHikariPoolMXBean().getActiveConnections()).isEqualTo(1);
        }

        drainAfterRestart(beforeRestart);

        assertThat(savedDrafts()).containsExactly(requestKey);
        assertThat(pool.getHikariPoolMXBean().getActiveConnections()).isZero();
    }

    @Test
    void killedWorkerAfterCommitLeavesLeaseAndRedeliversWithoutDuplicate(@TempDir Path directory) throws Exception {
        var draft = entry("committed without acknowledgment");
        queue().accept(draft);
        Path signal = directory.resolve("committed");
        Path log = directory.resolve("worker.log");
        Process child = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", workerClasspath(), CrashWorkerProcess.class.getName(), signal.toString(),
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword(),
                REDIS.getHost(), REDIS.getMappedPort(6379).toString())
                .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        PendingMessage beforeRestart;
        UUID originalRowId;
        String lease;
        try {
            await().atMost(Duration.ofSeconds(15)).until(() -> Files.exists(signal) || !child.isAlive());
            assertThat(Files.exists(signal)).as("child signaled completed DB commit. Worker output: %s",
                    Files.readString(log)).isTrue();
            assertThat(child.isAlive()).isTrue();
            assertThat(savedDrafts()).containsExactly(draft.requestKey());
            originalRowId = rowId(draft.requestKey());
            beforeRestart = pendingDelivery();
            lease = redis().get(WORKER_LEASE);
            assertThat(lease).isNotBlank();
        } finally {
            // Kill this forked JVM while its writer is paused before ACK and lease release.
            child.destroyForcibly();
            assertThat(child.waitFor(5, TimeUnit.SECONDS)).isTrue();
        }

        assertThat(redis().get(WORKER_LEASE)).isEqualTo(lease);
        assertThat(redis().pttl(WORKER_LEASE)).isPositive();
        assertThat(redis().xlen(FeedbackQueue.STREAM)).isEqualTo(1);
        worker(writer).runOnce();
        assertThat(pendingDelivery()).satisfies(delivery -> {
            assertThat(delivery.getId()).isEqualTo(beforeRestart.getId());
            assertThat(delivery.getConsumer()).isEqualTo(beforeRestart.getConsumer());
            assertThat(delivery.getRedeliveryCount()).isEqualTo(beforeRestart.getRedeliveryCount());
        });

        // Shorten the verified crashed worker's lease in this isolated Redis fixture.
        assertThat(redis().pexpire(WORKER_LEASE, 25)).isTrue();
        drainAfterRestart(beforeRestart);

        assertThat(savedDrafts()).containsExactly(draft.requestKey());
        assertThat(rowId(draft.requestKey())).isEqualTo(originalRowId);
        assertThat(pool.getHikariPoolMXBean().getActiveConnections()).isZero();
    }

    private static String workerClasspath() throws URISyntaxException {
        var entries = new LinkedHashSet<String>();
        // Gradle puts the test/runtime dependencies in its test classloader.
        for (var loader = CrashWorkerProcess.class.getClassLoader(); loader != null; loader = loader.getParent()) {
            if (loader instanceof URLClassLoader urls) {
                for (var url : urls.getURLs()) {
                    if ("file".equals(url.getProtocol())) entries.add(Path.of(url.toURI()).toString());
                }
            }
        }
        entries.add(System.getProperty("java.class.path"));
        return String.join(File.pathSeparator, entries);
    }

    private void drainAfterRestart(PendingMessage beforeRestart) {
        // Check the real consumer-group transfer before the replacement writer can acknowledge it.
        var replacementWriter = new FeedbackWriter(jdbc) {
            @Override
            public void persist(FeedbackEntry entry) {
                PendingMessage delivery = pendingDelivery();
                assertThat(delivery.getId()).isEqualTo(beforeRestart.getId());
                assertThat(delivery.getConsumer()).isNotEqualTo(beforeRestart.getConsumer());
                assertThat(delivery.getRedeliveryCount()).isGreaterThan(beforeRestart.getRedeliveryCount());
                writer.persist(entry);
            }
        };
        try (var replacementConnection = redisClient.connect()) {
            var replacementQueue = new FeedbackQueue(replacementConnection::sync, json);
            var restarted = new FeedbackWorker(replacementQueue, replacementWriter, Clock.systemUTC(),
                    Duration.ofMillis(25), "replacement-feedback-writer");
            drainWith(restarted);
        }
    }

    private void drainWith(FeedbackWorker worker) {
        await().atMost(Duration.ofSeconds(8)).pollInterval(Duration.ofMillis(50)).untilAsserted(() -> {
            worker.runOnce();
            assertThat(redis().xlen(FeedbackQueue.STREAM)).isZero();
            assertThat(redis().xpending(FeedbackQueue.STREAM, FeedbackQueue.GROUP).getCount()).isZero();
        });
    }

    private PendingMessage pendingDelivery() {
        var deliveries = redis().xpending(FeedbackQueue.STREAM, FeedbackQueue.GROUP, Range.unbounded(), Limit.from(2));
        assertThat(deliveries).hasSize(1);
        return deliveries.getFirst();
    }

    private List<UUID> savedDrafts() {
        return jdbc.queryForList(
                "SELECT request_key FROM public.feedback_submissions WHERE user_id = ?", UUID.class, userId);
    }

    private UUID rowId(UUID requestKey) {
        return jdbc.queryForObject("SELECT id FROM public.feedback_submissions WHERE user_id = ? AND request_key = ?",
                UUID.class, userId, requestKey);
    }

    private FeedbackEntry entry(String message) {
        return new FeedbackEntry(userId, UUID.randomUUID(), "BUG", List.of("REFERENCE"), message, "HOME",
                Instant.now().truncatedTo(ChronoUnit.MICROS));
    }

    private RedisCommands<String, String> redis() {
        return redisConnection.sync();
    }

    private FeedbackQueue queue() {
        return new FeedbackQueue(this::redis, json);
    }

    private FeedbackWorker worker(FeedbackWriter target) {
        return new FeedbackWorker(queue(), target, Clock.systemUTC(), Duration.ofMillis(25));
    }

    private MockMvc feedbackMvc(StaticListableBeanFactory beans, UserAccessTokenValidator validator) {
        var entryPoint = new JwtAuthenticationEntryPoint(json);
        // The production decoder runs the account-state validator after signature and claim checks.
        var security = new SecurityConfig(entryPoint, null, null, null, null, null, null, validator);
        ReflectionTestUtils.setField(security, "jwtSecret", JWT_KEY);
        ReflectionTestUtils.setField(security, "jwtIssuer", ISSUER);
        ReflectionTestUtils.setField(security, "jwtAudience", AUDIENCE);
        var provider = new JwtAuthenticationProvider(security.jwtDecoder());
        provider.setJwtAuthenticationConverter(security.jwtPrincipalAuthenticationConverter());
        var bearer = new BearerTokenAuthenticationFilter(new ProviderManager(provider));
        bearer.setBearerTokenResolver(security.refreshAwareBearerTokenResolver());
        bearer.setAuthenticationEntryPoint(entryPoint);
        return MockMvcBuilders.standaloneSetup(new FeedbackController(beans.getBeanProvider(FeedbackQueue.class)))
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .addFilters(new SecurityContextHolderFilter(new NullSecurityContextRepository()), bearer)
                .build();
    }

    private String signedToken() {
        Instant now = Instant.now();
        return Jwts.builder().issuer(ISSUER).subject(userId.toString()).audience().add(AUDIENCE).and()
                .issuedAt(Date.from(now)).expiration(Date.from(now.plusSeconds(60)))
                .signWith(Keys.hmacShaKeyFor(JWT_KEY.getBytes(StandardCharsets.UTF_8)), Jwts.SIG.HS256).compact();
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement
    static class TransactionConfiguration {
        static AnnotationConfigApplicationContext writerContext(JdbcTemplate jdbc, JdbcTransactionManager transactions) {
            var context = new AnnotationConfigApplicationContext();
            context.register(TransactionConfiguration.class, FeedbackWriter.class);
            context.registerBean(JdbcTemplate.class, () -> jdbc);
            context.registerBean(JdbcTransactionManager.class, () -> transactions);
            context.refresh();
            return context;
        }
    }

    public static final class CrashWorkerProcess {
        public static void main(String[] args) {
            Path signal = Path.of(args[0]);
            var config = new HikariConfig();
            config.setJdbcUrl(args[1]);
            config.setUsername(args[2]);
            config.setPassword(args[3]);
            config.setMaximumPoolSize(1);
            var redisUri = RedisURI.Builder.redis(args[4], Integer.parseInt(args[5]))
                    .withTimeout(Duration.ofSeconds(2)).build();
            try (var pool = new HikariDataSource(config);
                 var client = RedisClient.create(redisUri);
                 var connection = client.connect();
                 var context = TransactionConfiguration.writerContext(new JdbcTemplate(pool), new JdbcTransactionManager(pool))) {
                var transactionalWriter = context.getBean(FeedbackWriter.class);
                var pausedWriter = new FeedbackWriter(new JdbcTemplate(pool)) {
                    @Override
                    public void persist(FeedbackEntry entry) {
                        transactionalWriter.persist(entry);
                        try {
                            Files.writeString(signal, "committed");
                            new CountDownLatch(1).await(30, TimeUnit.SECONDS);
                        } catch (InterruptedException ex) {
                            Thread.currentThread().interrupt();
                            throw new IllegalStateException("Crash fixture interrupted", ex);
                        } catch (IOException ex) {
                            throw new IllegalStateException("Could not signal worker commit", ex);
                        }
                        throw new IllegalStateException("Crash fixture timed out");
                    }
                };
                var queue = new FeedbackQueue(connection::sync, new ObjectMapper().findAndRegisterModules());
                new FeedbackWorker(queue, pausedWriter).runOnce();
            }
        }
    }
}
