package com.java.bukae.user.repository.account;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.MountableFile;

import java.nio.file.Path;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("postgres")
@Testcontainers(disabledWithoutDocker = true)
class AccountWithdrawalPostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    @Test
    void lifecycleConstraintsEnforceIdentityUniquenessClaimShapeAndRestrictedUserForeignKeys() throws Exception {
        JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
        UUID userId = UUID.randomUUID();
        jdbc.execute("CREATE TABLE public.users (id uuid PRIMARY KEY)");
        jdbc.update("INSERT INTO public.users(id) VALUES (?)", userId);
        jdbc.execute("""
                CREATE TABLE public.credit_events (
                    event_id uuid PRIMARY KEY,
                    event_type varchar(30) NOT NULL,
                    CONSTRAINT ck_credit_events_type CHECK (event_type IN ('GRANT'))
                )
                """);
        jdbc.execute("""
                CREATE TABLE public.credit_history (
                    id bigint PRIMARY KEY,
                    type varchar(30) NOT NULL
                )
                """);
        applyLifecycleSql();

        UUID tombstoneId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO public.account_identity_tombstones(
                    tombstone_id, provider, provider_subject_hash, withdrawn_user_id,
                    beta_granted, created_at, updated_at)
                VALUES (?, 'google', 'hash-1', ?, false, now(), now())
                """, tombstoneId, userId);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO public.account_identity_tombstones(
                    tombstone_id, provider, provider_subject_hash, withdrawn_user_id,
                    beta_granted, created_at, updated_at)
                VALUES (?, 'google', 'hash-1', ?, false, now(), now())
                """, UUID.randomUUID(), userId)).isInstanceOf(RuntimeException.class);

        UUID cleanupId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO public.account_withdrawal_cleanups(
                    cleanup_id, user_id, status, next_attempt_at, created_at, updated_at)
                VALUES (?, ?, 'PENDING', now(), now(), now())
                """, cleanupId, userId);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO public.account_withdrawal_cleanups(
                    cleanup_id, user_id, status, processing_started_at, claim_token,
                    next_attempt_at, created_at, updated_at)
                VALUES (?, ?, 'PROCESSING', NULL, NULL, now(), now(), now())
                """, UUID.randomUUID(), userId)).isInstanceOf(RuntimeException.class);
        UUID claimToken = UUID.randomUUID();
        jdbc.update("""
                UPDATE public.account_withdrawal_cleanups
                SET status = 'PROCESSING', processing_started_at = now(), claim_token = ?
                WHERE cleanup_id = ?
                """, claimToken, cleanupId);
        assertThat(jdbc.queryForObject("SELECT claim_token FROM public.account_withdrawal_cleanups WHERE cleanup_id = ?", UUID.class, cleanupId))
                .isEqualTo(claimToken);

        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM pg_constraint
                WHERE conrelid IN ('public.account_identity_tombstones'::regclass,
                                   'public.account_withdrawal_cleanups'::regclass)
                  AND contype = 'f'
                  AND pg_get_constraintdef(oid) ILIKE '%ON DELETE RESTRICT%'
                """, Integer.class)).isEqualTo(2);

        assertThat(applyVerificationSql().getExitCode())
                .as("read-only verification gate must reject an incomplete fixture")
                .isNotZero();
    }

    private void applyLifecycleSql() throws Exception {
        Path sql = Path.of(System.getProperty("user.dir"), "..", "ops", "database",
                "2026-07-16-account-withdrawal-lifecycle.sql").normalize();
        POSTGRES.copyFileToContainer(MountableFile.forHostPath(sql), "/tmp/account-withdrawal-lifecycle.sql");
        org.testcontainers.containers.Container.ExecResult result = POSTGRES.execInContainer(
                "env", "PGPASSWORD=" + POSTGRES.getPassword(), "psql",
                "-U", POSTGRES.getUsername(), "-d", POSTGRES.getDatabaseName(),
                "--set", "ON_ERROR_STOP=1", "--file", "/tmp/account-withdrawal-lifecycle.sql");
        assertThat(result.getExitCode()).withFailMessage(result.getStderr()).isZero();
    }

    private org.testcontainers.containers.Container.ExecResult applyVerificationSql() throws Exception {
        Path sql = Path.of(System.getProperty("user.dir"), "..", "ops", "database",
                "2026-07-17-account-withdrawal-schema-verification.sql").normalize();
        POSTGRES.copyFileToContainer(MountableFile.forHostPath(sql), "/tmp/account-withdrawal-schema-verification.sql");
        return POSTGRES.execInContainer(
                "env", "PGPASSWORD=" + POSTGRES.getPassword(), "psql",
                "-U", POSTGRES.getUsername(), "-d", POSTGRES.getDatabaseName(),
                "--set", "ON_ERROR_STOP=1", "--file", "/tmp/account-withdrawal-schema-verification.sql");
    }
}
