package com.java.bukae.user.repository.account;

import com.java.bukae.ApiServerApplication;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.MountableFile;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("postgres")
@Testcontainers(disabledWithoutDocker = true)
class AccountWithdrawalMigrationPostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    @Test
    void appliesLifecycleMigrationTwicePreservesFixtureAndBootsFullApplicationWithValidate() throws Exception {
        try (ConfigurableApplicationContext ignored = startApplication("create")) {
            assertThat(ignored.isActive()).isTrue();
        }

        JdbcTemplate jdbc = jdbc();
        restorePreMigrationShape(jdbc);
        ensureReferenceRecoveryColumns(jdbc);

        UUID userId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();
        UUID creditEventId = UUID.randomUUID();
        UUID refreshFamilyId = UUID.randomUUID();
        seedFixture(jdbc, userId, projectId, paymentId, creditEventId, refreshFamilyId);

        Map<String, Object> userBefore = jdbc.queryForMap(
                "SELECT id, email, status, provider, provider_id FROM public.users WHERE id = ?", userId);
        Map<String, Object> paymentBefore = jdbc.queryForMap("""
                SELECT payment_transaction_id, user_id, status, amount_krw, currency, payment_origin
                FROM public.payment_transactions WHERE payment_transaction_id = ?
                """, paymentId);
        Map<String, Object> creditBefore = jdbc.queryForMap("""
                SELECT event_id, user_id, event_type, status, requested_amount, committed_amount,
                       released_amount, balance_snapshot, idempotency_key
                FROM public.credit_events WHERE event_id = ?
                """, creditEventId);
        Map<String, Object> roleBefore = jdbc.queryForMap(
                "SELECT user_id, role FROM public.user_roles WHERE user_id = ?", userId);
        Map<String, Object> refreshBefore = jdbc.queryForMap("""
                SELECT id, user_id, family_id, token_hash, revoked_at
                FROM public.refresh_tokens WHERE family_id = ?
                """, refreshFamilyId);
        Map<String, Object> projectBefore = jdbc.queryForMap("""
                SELECT project_id, user_id, status, current_step
                FROM public.projects WHERE project_id = ?
                """, projectId);
        List<Map<String, Object>> legacyEventRowsBefore = jdbc.queryForList("""
                SELECT event_id, event_type, status, requested_amount, committed_amount,
                       released_amount, balance_snapshot, idempotency_key
                FROM public.credit_events WHERE user_id = ? ORDER BY event_id
                """, userId);
        List<Map<String, Object>> legacyHistoryRowsBefore = jdbc.queryForList("""
                SELECT id, type, status, amount, balance_snapshot, description
                FROM public.credit_history WHERE user_id = ? ORDER BY id
                """, userId);
        Map<String, Object> countsBefore = jdbc.queryForMap(snapshotCountsSql());

        var firstMigration = applySql("2026-07-16-account-withdrawal-lifecycle.sql",
                "/tmp/account-withdrawal-lifecycle.sql");
        assertThat(firstMigration.getExitCode())
                .withFailMessage("lifecycle migration first run stderr: %s", firstMigration.getStderr())
                .isZero();
        var renewalSchema = applySql("2026-08-24-renewal-snapshot-and-credit-spendability.sql",
                "/tmp/renewal-snapshot-and-credit-spendability.sql");
        assertThat(renewalSchema.getExitCode())
                .withFailMessage("renewal schema migration stderr: %s", renewalSchema.getStderr())
                .isZero();
        UUID withdrawalEventId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO public.credit_events(
                    event_id, user_id, event_type, status, requested_amount,
                    committed_amount, released_amount, balance_snapshot,
                    idempotency_key, description, version, created_at, updated_at)
                VALUES (?, ?, 'ACCOUNT_WITHDRAWAL', 'SETTLED', 1, 1, 0, 0, ?,
                        'migration account withdrawal probe', 0, now(), now())
                """, withdrawalEventId, userId, "withdrawal-probe-" + withdrawalEventId);
        jdbc.update("""
                INSERT INTO public.credit_history(
                    user_id, type, status, amount, balance_snapshot, description, created_at)
                VALUES (?, 'ACCOUNT_WITHDRAWAL', 'SUCCESS', -1, 0,
                        'migration account withdrawal probe', now())
                """, userId);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO public.credit_events(
                    event_id, user_id, event_type, status, requested_amount,
                    committed_amount, released_amount, balance_snapshot,
                    idempotency_key, description, version, created_at, updated_at)
                VALUES (?, ?, 'UNKNOWN', 'SETTLED', 1, 1, 0, 0, ?, 'unknown probe', 0, now(), now())
                """, UUID.randomUUID(), userId, "unknown-probe-" + UUID.randomUUID()))
                .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO public.credit_history(
                    user_id, type, status, amount, balance_snapshot, description, created_at)
                VALUES (?, 'UNKNOWN', 'SUCCESS', -1, 0, 'unknown probe', now())
                """, userId)).isInstanceOf(RuntimeException.class);
        var secondMigration = applySql("2026-07-16-account-withdrawal-lifecycle.sql",
                "/tmp/account-withdrawal-lifecycle.sql");
        assertThat(secondMigration.getExitCode())
                .withFailMessage("lifecycle migration second run stderr: %s", secondMigration.getStderr())
                .isZero();

        assertThat(jdbc.queryForMap(
                "SELECT id, email, status, provider, provider_id FROM public.users WHERE id = ?", userId))
                .isEqualTo(userBefore);
        assertThat(jdbc.queryForMap("""
                SELECT payment_transaction_id, user_id, status, amount_krw, currency, payment_origin
                FROM public.payment_transactions WHERE payment_transaction_id = ?
                """, paymentId)).isEqualTo(paymentBefore);
        assertThat(jdbc.queryForMap("""
                SELECT event_id, user_id, event_type, status, requested_amount, committed_amount,
                       released_amount, balance_snapshot, idempotency_key
                FROM public.credit_events WHERE event_id = ?
                """, creditEventId)).isEqualTo(creditBefore);
        assertThat(jdbc.queryForMap(
                "SELECT user_id, role FROM public.user_roles WHERE user_id = ?", userId))
                .isEqualTo(roleBefore);
        assertThat(jdbc.queryForMap("""
                SELECT id, user_id, family_id, token_hash, revoked_at
                FROM public.refresh_tokens WHERE family_id = ?
                """, refreshFamilyId)).isEqualTo(refreshBefore);
        assertThat(jdbc.queryForMap("""
                SELECT project_id, user_id, status, current_step
                FROM public.projects WHERE project_id = ?
                """, projectId)).isEqualTo(projectBefore);
        for (Map<String, Object> legacyEvent : legacyEventRowsBefore) {
            assertThat(jdbc.queryForMap("""
                    SELECT event_id, event_type, status, requested_amount, committed_amount,
                           released_amount, balance_snapshot, idempotency_key
                    FROM public.credit_events WHERE event_id = ?
                    """, legacyEvent.get("event_id"))).isEqualTo(legacyEvent);
        }
        for (Map<String, Object> legacyHistory : legacyHistoryRowsBefore) {
            assertThat(jdbc.queryForMap("""
                    SELECT id, type, status, amount, balance_snapshot, description
                    FROM public.credit_history WHERE id = ?
                    """, legacyHistory.get("id"))).isEqualTo(legacyHistory);
        }
        Map<String, Object> countsAfter = jdbc.queryForMap(snapshotCountsSql());
        assertThat(countsAfter.get("users_count")).isEqualTo(countsBefore.get("users_count"));
        assertThat(countsAfter.get("projects_count")).isEqualTo(countsBefore.get("projects_count"));
        assertThat(countsAfter.get("payments_count")).isEqualTo(countsBefore.get("payments_count"));
        assertThat(countsAfter.get("roles_count")).isEqualTo(countsBefore.get("roles_count"));
        assertThat(countsAfter.get("refresh_tokens_count")).isEqualTo(countsBefore.get("refresh_tokens_count"));
        assertThat(((Number) countsAfter.get("credit_events_count")).longValue())
                .isEqualTo(((Number) countsBefore.get("credit_events_count")).longValue() + 1L);
        assertThat(((Number) countsAfter.get("credit_history_count")).longValue())
                .isEqualTo(((Number) countsBefore.get("credit_history_count")).longValue() + 1L);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM public.credit_events WHERE event_id = ? AND event_type = 'ACCOUNT_WITHDRAWAL'",
                Integer.class, withdrawalEventId)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM public.credit_history WHERE user_id = ? AND type = 'ACCOUNT_WITHDRAWAL'",
                Integer.class, userId)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT beta_initial_grant_eligible FROM public.users WHERE id = ?", Boolean.class, userId))
                .isTrue();

        var verification = executeSql("2026-07-17-account-withdrawal-schema-verification.sql",
                "/tmp/account-withdrawal-schema-verification.sql");
        assertThat(verification.getExitCode())
                .withFailMessage("verification stderr: %s", verification.getStderr())
                .isZero();

        jdbc.update("""
                INSERT INTO public.account_withdrawal_cleanups(
                    cleanup_id, user_id, status, next_attempt_at, created_at, updated_at)
                VALUES (?, ?, 'PENDING', now(), now(), now())
                """, UUID.randomUUID(), userId);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM public.account_withdrawal_cleanups WHERE user_id = ?",
                Integer.class, userId)).isEqualTo(1);

        jdbc.update("UPDATE public.users SET status = 'WITHDRAWN' WHERE id = ?", userId);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM public.payment_transactions WHERE user_id = ?", Integer.class, userId))
                .isEqualTo(1);

        try (ConfigurableApplicationContext validation = startApplication("validate")) {
            assertThat(validation.isActive()).isTrue();
        }

        jdbc.execute("ALTER TABLE public.ai_observability_events ALTER COLUMN privacy_classification DROP NOT NULL");
        var nullableTelemetryDrift = executeSql("2026-07-17-account-withdrawal-schema-verification.sql",
                "/tmp/account-withdrawal-schema-verification.sql");
        assertThat(nullableTelemetryDrift.getExitCode())
                .withFailMessage("nullable telemetry drift should fail verification: %s",
                        nullableTelemetryDrift.getStderr())
                .isNotZero();

        jdbc.execute("ALTER TABLE public.ai_observability_events ALTER COLUMN privacy_classification SET NOT NULL");
        jdbc.execute("ALTER TABLE public.product_events ALTER COLUMN redaction_status TYPE text USING redaction_status::text");
        var typeTelemetryDrift = executeSql("2026-07-17-account-withdrawal-schema-verification.sql",
                "/tmp/account-withdrawal-schema-verification.sql");
        assertThat(typeTelemetryDrift.getExitCode())
                .withFailMessage("string telemetry type drift should fail verification: %s",
                        typeTelemetryDrift.getStderr())
                .isNotZero();
    }

    private ConfigurableApplicationContext startApplication(String ddlMode) {
        var environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource(
                "account-withdrawal-test-overrides",
                Map.ofEntries(
                        Map.entry("spring.main.web-application-type", "none"),
                        Map.entry("spring.datasource.url", POSTGRES.getJdbcUrl()),
                        Map.entry("spring.datasource.username", POSTGRES.getUsername()),
                        Map.entry("spring.datasource.password", POSTGRES.getPassword()),
                        Map.entry("spring.datasource.driver-class-name", POSTGRES.getDriverClassName()),
                        Map.entry("spring.jpa.database-platform", "org.hibernate.dialect.PostgreSQLDialect"),
                        Map.entry("spring.jpa.hibernate.ddl-auto", ddlMode),
                        Map.entry("spring.jpa.open-in-view", "false"),
                        Map.entry("spring.flyway.enabled", "false"),
                        Map.entry("spring.task.scheduling.enabled", "false"),
                        Map.entry("app.temporal.enabled", "false"),
                        Map.entry("app.observability.retention.enabled", "false"),
                        Map.entry("app.schema.reference-template-compatibility.enabled", "false"))));
        return new SpringApplicationBuilder(ApiServerApplication.class)
                .environment(environment)
                .profiles("test")
                .run();
    }

    private JdbcTemplate jdbc() {
        return new JdbcTemplate(new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
    }

    private void restorePreMigrationShape(JdbcTemplate jdbc) {
        jdbc.execute("DROP TABLE IF EXISTS public.account_withdrawal_cleanups CASCADE");
        jdbc.execute("DROP TABLE IF EXISTS public.account_identity_tombstones CASCADE");
        jdbc.execute("ALTER TABLE public.users DROP COLUMN IF EXISTS withdrawn_at");
        jdbc.execute("ALTER TABLE public.users DROP COLUMN IF EXISTS anonymized_at");
        jdbc.execute("ALTER TABLE public.users DROP COLUMN IF EXISTS access_revoked_at");
        jdbc.execute("ALTER TABLE public.users DROP COLUMN IF EXISTS beta_initial_grant_eligible");
        jdbc.execute("ALTER TABLE public.credit_events DROP CONSTRAINT IF EXISTS ck_credit_events_type_v2");
        jdbc.execute("ALTER TABLE public.credit_events DROP CONSTRAINT IF EXISTS ck_credit_events_type");
        jdbc.execute("""
                ALTER TABLE public.credit_events ADD CONSTRAINT ck_credit_events_type CHECK (
                    event_type IN ('GRANT', 'RESERVATION', 'USE', 'SYSTEM_REFUND', 'PURCHASE_REFUND',
                                   'SUBSCRIPTION_REFUND', 'EXPIRY', 'ADMIN_ADJUSTMENT'))
                """);
        jdbc.execute("ALTER TABLE public.credit_history DROP CONSTRAINT IF EXISTS ck_credit_history_type");
        jdbc.execute("ALTER TABLE public.credit_history DROP CONSTRAINT IF EXISTS credit_history_type_check");
        jdbc.execute("""
                ALTER TABLE public.credit_history ADD CONSTRAINT credit_history_type_check CHECK (
                    type IN ('CHARGE', 'USE', 'EVENT', 'REFUND', 'PURCHASE_REFUND',
                             'SUBSCRIPTION_REFUND', 'ADMIN'))
                """);

        jdbc.execute("ALTER TABLE public.credit_allocations ADD CONSTRAINT fk_credit_allocations_user_id "
                + "FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE");
        jdbc.execute("ALTER TABLE public.credit_buckets ADD CONSTRAINT fk_credit_buckets_user_id "
                + "FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE");
        jdbc.execute("ALTER TABLE public.credit_events ADD CONSTRAINT fk_credit_events_user_id "
                + "FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE");
        jdbc.execute("ALTER TABLE public.payment_transactions ADD CONSTRAINT fk_payment_transactions_user "
                + "FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE RESTRICT");
        jdbc.execute("ALTER TABLE public.subscription_periods ADD CONSTRAINT fk_subscription_periods_user_id "
                + "FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE");
        jdbc.execute("ALTER TABLE public.subscriptions ADD CONSTRAINT fk_subscriptions_user_id "
                + "FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE");
        jdbc.execute("ALTER TABLE public.top_up_purchases ADD CONSTRAINT fk_top_up_purchases_user_id "
                + "FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE");
        jdbc.execute("ALTER TABLE public.user_credits ADD CONSTRAINT fk_user_credits_user_id "
                + "FOREIGN KEY (user_id) REFERENCES public.users(id) ON DELETE CASCADE");
    }

    private void ensureReferenceRecoveryColumns(JdbcTemplate jdbc) {
        jdbc.execute("ALTER TABLE public.credit_events ADD COLUMN IF NOT EXISTS reference_recovery_state varchar(32)");
        jdbc.execute("ALTER TABLE public.credit_events ADD COLUMN IF NOT EXISTS reference_recovery_claim_token uuid");
        jdbc.execute("ALTER TABLE public.credit_events ADD COLUMN IF NOT EXISTS reference_recovery_claimed_at timestamp");
        jdbc.execute("ALTER TABLE public.credit_events ADD COLUMN IF NOT EXISTS reference_recovery_attempt_count integer NOT NULL DEFAULT 0");
        jdbc.execute("ALTER TABLE public.credit_events ALTER COLUMN reference_recovery_attempt_count SET DEFAULT 0");
        jdbc.execute("ALTER TABLE public.credit_events ADD COLUMN IF NOT EXISTS reference_recovery_terminal_at timestamp");
    }

    private void seedFixture(
            JdbcTemplate jdbc,
            UUID userId,
            UUID projectId,
            UUID paymentId,
            UUID creditEventId,
            UUID refreshFamilyId) {
        jdbc.update("""
                INSERT INTO public.users(
                    id, email, name, provider, provider_id, status,
                    grade, expired_at, auto_renewal, agree_marketing,
                    created_at, updated_at)
                VALUES (?, ?, 'Existing User', 'google', 'subject-1', 'ACTIVE',
                        'FREE', NULL, false, false, now(), now())
                """, userId, "existing-" + userId + "@example.test");
        jdbc.update("INSERT INTO public.user_roles(user_id, role) VALUES (?, 'USER')", userId);
        jdbc.update("""
                INSERT INTO public.projects(
                    project_id, user_id, status, current_step, history_visibility, created_at, updated_at)
                VALUES (?, ?, 'CREATED', 'PROJECT_CREATED', 'VISIBLE', now(), now())
                """, projectId, userId);
        jdbc.update("""
                INSERT INTO public.payment_transactions(
                    payment_transaction_id, user_id, product_code, status, payment_origin,
                    amount_krw, currency, idempotency_key, payment_reference, subscription_id,
                    paid_at, receipt_url, status_changed_at, version, created_at, updated_at)
                VALUES (?, ?, 'PRO_MONTHLY', 'PAID', 'MANUAL_TEST', 13800, 'KRW', ?, ?, NULL,
                        TIMESTAMP '2026-07-15 12:30:00', NULL, TIMESTAMP '2026-07-15 12:30:00',
                        0, TIMESTAMP '2026-07-15 12:29:00', TIMESTAMP '2026-07-15 12:30:00')
                """, paymentId, userId, "legacy-key-" + paymentId, "manual:" + paymentId);
        for (String eventType : List.of("GRANT", "RESERVATION", "USE", "SYSTEM_REFUND",
                "PURCHASE_REFUND", "SUBSCRIPTION_REFUND", "EXPIRY", "ADMIN_ADJUSTMENT")) {
            UUID legacyEventId = eventType.equals("GRANT") ? creditEventId : UUID.randomUUID();
            jdbc.update("""
                    INSERT INTO public.credit_events(
                        event_id, user_id, event_type, status, requested_amount,
                        committed_amount, released_amount, balance_snapshot,
                        idempotency_key, description, version, created_at, updated_at)
                    VALUES (?, ?, ?, 'SETTLED', 3000, 3000, 0, 3000, ?, ?, 0, now(), now())
                    """, legacyEventId, userId, eventType, "legacy-" + legacyEventId,
                    "legacy " + eventType);
        }
        for (String historyType : List.of("CHARGE", "USE", "EVENT", "REFUND", "PURCHASE_REFUND",
                "SUBSCRIPTION_REFUND", "ADMIN")) {
            jdbc.update("""
                    INSERT INTO public.credit_history(
                        user_id, type, status, amount, balance_snapshot, description, created_at)
                    VALUES (?, ?, 'SUCCESS', 3000, 3000, ?, now())
                    """, userId, historyType, "legacy " + historyType);
        }
        jdbc.update("""
                INSERT INTO public.refresh_tokens(
                    token_hash, user_id, family_id, expires_at, created_at, updated_at)
                VALUES (?, ?, ?, TIMESTAMP '2026-07-22 12:00:00', now(), now())
                """, "hash-" + refreshFamilyId, userId, refreshFamilyId);
    }

    private String snapshotCountsSql() {
        return """
                SELECT
                    (SELECT count(*) FROM public.users) AS users_count,
                    (SELECT count(*) FROM public.projects) AS projects_count,
                    (SELECT count(*) FROM public.payment_transactions) AS payments_count,
                    (SELECT count(*) FROM public.credit_events) AS credit_events_count,
                    (SELECT count(*) FROM public.credit_history) AS credit_history_count,
                    (SELECT count(*) FROM public.user_roles) AS roles_count,
                    (SELECT count(*) FROM public.refresh_tokens) AS refresh_tokens_count
                """;
    }

    private org.testcontainers.containers.Container.ExecResult applySql(String fileName, String containerPath)
            throws Exception {
        return executeSql(fileName, containerPath);
    }

    private org.testcontainers.containers.Container.ExecResult executeSql(String fileName, String containerPath)
            throws Exception {
        Path sql = Path.of(System.getProperty("user.dir"), "..", "ops", "database", fileName).normalize();
        POSTGRES.copyFileToContainer(MountableFile.forHostPath(sql), containerPath);
        return POSTGRES.execInContainer(
                "env", "PGPASSWORD=" + POSTGRES.getPassword(), "psql",
                "-U", POSTGRES.getUsername(), "-d", POSTGRES.getDatabaseName(),
                "--set", "ON_ERROR_STOP=1", "--file", containerPath);
    }
}
