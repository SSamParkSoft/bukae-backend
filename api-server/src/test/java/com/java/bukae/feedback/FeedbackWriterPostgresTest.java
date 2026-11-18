package com.java.bukae.feedback;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.MountableFile;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

@Tag("postgres")
@Timeout(20)
@Testcontainers(disabledWithoutDocker = true)
class FeedbackWriterPostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    private static JdbcTemplate jdbc;
    private static TransactionTemplate transaction;

    @BeforeAll
    static void migrate() throws Exception {
        var dataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        jdbc = new JdbcTemplate(dataSource);
        transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        jdbc.execute("""
                CREATE TABLE public.users (id uuid PRIMARY KEY, status varchar(20) NOT NULL, withdrawn_at timestamptz);
                CREATE ROLE anon;
                CREATE ROLE authenticated;
                CREATE ROLE service_role BYPASSRLS;
                CREATE ROLE unprivileged;
                ALTER DEFAULT PRIVILEGES IN SCHEMA public
                    GRANT ALL ON TABLES TO PUBLIC, anon, authenticated, service_role;
                """);
        Path migration = Path.of("..", "ops", "database", "2026-11-18-feedback-submissions.sql").toAbsolutePath();
        POSTGRES.copyFileToContainer(MountableFile.forHostPath(migration), "/tmp/feedback-submissions.sql");
        var result = POSTGRES.execInContainer("psql", "-U", POSTGRES.getUsername(), "-d", POSTGRES.getDatabaseName(),
                "--set", "ON_ERROR_STOP=1", "--file", "/tmp/feedback-submissions.sql");
        assertThat(result.getExitCode()).withFailMessage(result.getStderr()).isZero();
    }

    @Test
    void migrationRemovesLegacyApiGrantsAndEnablesRls() {
        assertThat(jdbc.queryForObject("""
                SELECT relrowsecurity FROM pg_class WHERE oid = 'public.feedback_submissions'::regclass
                """, Boolean.class)).isTrue();
        for (String role : List.of("anon", "authenticated", "service_role", "unprivileged")) {
            assertThat(jdbc.queryForObject("""
                    SELECT has_table_privilege(?, 'public.feedback_submissions',
                        'SELECT, INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER')
                    """, Boolean.class, role)).as(role).isFalse();
        }
    }

    @Test
    void databaseEnforcesPayloadAndCascadesPhysicalAccountDeletion() {
        UUID userId = activeUser();
        String maxMessage = "안🚀".repeat(150);
        insert(userId, "OTHER", maxMessage, "HOME", "REFERENCE", "OTHER");
        assertThat(submissions(userId)).isEqualTo(1);
        assertThatThrownBy(() -> insert(userId, "BUG", null, "HOME", "OTHER"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insert(userId, "OTHER", "", "HOME", "REFERENCE"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insert(userId, "BUG", null, "HOME", "REFERENCE", null))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insert(userId, "BUG", null, "HOME", "UNKNOWN"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insert(userId, "BUG", null, "HOME"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insert(userId, "BUG", maxMessage + "🚀", "HOME", "REFERENCE"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insert(userId, "BUG", null, "/analysis?project=unknown", "REFERENCE"))
                .isInstanceOf(DataIntegrityViolationException.class);

        jdbc.update("DELETE FROM public.users WHERE id = ?", userId);

        assertThat(submissions(userId)).isZero();
    }

    @Test
    void sameKeyConflictPreservesTheFirstNormalizedPayloadAndAcceptanceTime() {
        UUID userId = activeUser();
        UUID requestKey = UUID.randomUUID();
        Instant firstAcceptedAt = Instant.parse("2026-11-18T00:00:00Z");
        var writer = new FeedbackWriter(jdbc);
        var accepted = new FeedbackEntry(userId, requestKey, "BUG", List.of("REFERENCE"),
                null, "HOME", firstAcceptedAt);
        transaction.executeWithoutResult(status -> writer.persist(accepted));
        var conflicting = new FeedbackEntry(userId, requestKey, "BUG", List.of("REFERENCE"),
                "다른 내용", "HOME", firstAcceptedAt.plusSeconds(1));

        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> writer.persist(conflicting)))
                .isInstanceOf(FeedbackWriter.PayloadConflictException.class);

        assertThat(submissions(userId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                        SELECT created_at FROM public.feedback_submissions WHERE user_id = ?
                        """, (rs, row) -> rs.getObject(1, OffsetDateTime.class), userId).toInstant())
                .isEqualTo(firstAcceptedAt);
        assertThat(jdbc.queryForObject("SELECT message FROM public.feedback_submissions WHERE user_id = ?",
                String.class, userId)).isNull();
    }

    @Test
    void queuedWriterWaitsForWithdrawalAndCleanupCannotBeUndoneByRedelivery() throws Exception {
        UUID userId = activeUser();
        UUID otherUser = activeUser();
        var writer = new FeedbackWriter(jdbc);
        var acceptedBeforeWithdrawal = entry(userId);
        var queued = entry(userId);
        transaction.executeWithoutResult(status -> {
            writer.persist(acceptedBeforeWithdrawal);
            writer.persist(entry(otherUser));
        });

        try (var worker = Executors.newVirtualThreadPerTaskExecutor()) {
            // Hold the same lock the account withdrawal transaction holds at the status update.
            var pending = transaction.execute(status -> {
                int withdrawingPid = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
                jdbc.update("UPDATE public.users SET status = 'WITHDRAWN', withdrawn_at = now() WHERE id = ?", userId);
                var delivery = worker.submit(() -> transaction.executeWithoutResult(tx -> writer.persist(queued)));
                // pg_locks shows current waiters even inside this open transaction.
                await().atMost(Duration.ofSeconds(3)).until(() -> Boolean.TRUE.equals(jdbc.queryForObject("""
                        SELECT EXISTS (SELECT 1 FROM pg_locks WHERE NOT granted AND ? = ANY(pg_blocking_pids(pid)))
                        """, Boolean.class, withdrawingPid)));
                return delivery;
            });
            pending.get(5, TimeUnit.SECONDS);
        }

        assertThat(submissions(userId)).isEqualTo(1);
        transaction.executeWithoutResult(status -> {
            writer.deleteForWithdrawnUser(userId);
            status.setRollbackOnly();
        });
        assertThat(submissions(userId)).isEqualTo(1);

        transaction.executeWithoutResult(status -> writer.deleteForWithdrawnUser(userId));
        transaction.executeWithoutResult(status -> writer.persist(acceptedBeforeWithdrawal));
        assertThat(submissions(userId)).isZero();
        assertThat(submissions(otherUser)).isEqualTo(1);
    }

    private static UUID activeUser() {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO public.users (id, status) VALUES (?, 'ACTIVE')", id);
        return id;
    }

    @Test
    void quarantinePurgeKeepsLiveAndBannedOwners() {
        UUID active = activeUser();
        UUID banned = activeUser();
        UUID gone = UUID.randomUUID();
        UUID withdrawn = activeUser();
        jdbc.update("UPDATE public.users SET status = 'BANNED' WHERE id = ?", banned);
        jdbc.update("UPDATE public.users SET status = 'WITHDRAWN', withdrawn_at = now() WHERE id = ?", withdrawn);

        assertThat(new FeedbackWriter(jdbc).withdrawnOrMissing(Set.of(active, banned, gone, withdrawn)))
                .containsExactlyInAnyOrder(gone, withdrawn);
    }

    private static FeedbackEntry entry(UUID userId) {
        return new FeedbackEntry(userId, UUID.randomUUID(), "BUG", List.of("REFERENCE"), null, "HOME", Instant.now());
    }

    private static int submissions(UUID userId) {
        return jdbc.queryForObject("SELECT count(*) FROM public.feedback_submissions WHERE user_id = ?", Integer.class, userId);
    }

    private static void insert(UUID userId, String category, String message, String sourcePage, String... areas) {
        jdbc.update("""
                INSERT INTO public.feedback_submissions (id, user_id, category, areas, message, source_page, request_key)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), userId, category, new SqlArrayValue("text", (Object[]) areas), message,
                sourcePage, UUID.randomUUID());
    }
}
