package com.java.bukae.user.repository.account;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.MountableFile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;

import java.nio.file.Path;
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
    void appliesLifecycleMigrationTwicePreservesFixtureAndValidatesMappings() throws Exception {
        JdbcTemplate jdbc = jdbc();
        createPreMigrationFixture(jdbc);

        UUID userId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();
        UUID creditEventId = UUID.randomUUID();
        UUID refreshFamilyId = UUID.randomUUID();
        seedFixture(jdbc, userId, projectId, paymentId, creditEventId, refreshFamilyId);

        Map<String, Object> before = jdbc.queryForMap("""
                SELECT
                    (SELECT count(*) FROM public.users) AS users_count,
                    (SELECT count(*) FROM public.projects) AS projects_count,
                    (SELECT count(*) FROM public.payment_transactions) AS payments_count,
                    (SELECT coalesce(sum(amount_krw), 0) FROM public.payment_transactions) AS payment_amount,
                    (SELECT count(*) FROM public.credit_events) AS credit_events_count,
                    (SELECT count(*) FROM public.user_roles) AS roles_count,
                    (SELECT count(*) FROM public.refresh_tokens) AS refresh_tokens_count
                """);

        applySql("2026-07-16-account-withdrawal-lifecycle.sql", "/tmp/account-withdrawal-lifecycle.sql");
        applySql("2026-07-16-account-withdrawal-lifecycle.sql", "/tmp/account-withdrawal-lifecycle.sql");

        jdbc.update("UPDATE public.users SET status = 'WITHDRAWN' WHERE id = ?", userId);

        Map<String, Object> after = jdbc.queryForMap("""
                SELECT
                    (SELECT count(*) FROM public.users) AS users_count,
                    (SELECT count(*) FROM public.projects) AS projects_count,
                    (SELECT count(*) FROM public.payment_transactions) AS payments_count,
                    (SELECT coalesce(sum(amount_krw), 0) FROM public.payment_transactions) AS payment_amount,
                    (SELECT count(*) FROM public.credit_events) AS credit_events_count,
                    (SELECT count(*) FROM public.user_roles) AS roles_count,
                    (SELECT count(*) FROM public.refresh_tokens) AS refresh_tokens_count
                """);
        assertThat(after).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT beta_initial_grant_eligible FROM public.users WHERE id = ?", Boolean.class, userId))
                .isTrue();
        assertThat(jdbc.queryForObject("SELECT status FROM public.users WHERE id = ?", String.class, userId))
                .isEqualTo("WITHDRAWN");
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM public.payment_transactions WHERE user_id = ?", Integer.class, userId))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT amount_krw FROM public.payment_transactions WHERE payment_transaction_id = ?", Long.class, paymentId))
                .isEqualTo(13_800L);
        assertThat(jdbc.queryForObject("SELECT project_id FROM public.projects WHERE project_id = ?", UUID.class, projectId))
                .isEqualTo(projectId);
        assertThat(jdbc.queryForObject("SELECT user_id FROM public.refresh_tokens WHERE family_id = ?", UUID.class, refreshFamilyId))
                .isEqualTo(userId);

        jdbc.update("""
                INSERT INTO public.account_withdrawal_cleanups(
                    cleanup_id, user_id, status, next_attempt_at, created_at, updated_at)
                VALUES (?, ?, 'PENDING', now(), now(), now())
                """, UUID.randomUUID(), userId);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM public.account_withdrawal_cleanups WHERE user_id = ?",
                Integer.class,
                userId)).isEqualTo(1);

        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM pg_constraint
                WHERE conrelid = 'public.account_identity_tombstones'::regclass
                  AND conname = 'uk_account_identity_tombstones_identity'
                """, Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM pg_constraint
                WHERE conrelid = 'public.account_withdrawal_cleanups'::regclass
                  AND conname IN ('uk_account_withdrawal_cleanups_user',
                                  'ck_account_withdrawal_cleanups_status',
                                  'ck_account_withdrawal_cleanups_claim')
                """, Integer.class)).isEqualTo(3);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM pg_constraint
                WHERE conrelid = 'public.credit_events'::regclass
                  AND conname = 'ck_credit_events_type_v2'
                """, Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*)
                FROM pg_constraint pc
                JOIN pg_class relation ON relation.oid = pc.conrelid
                JOIN pg_namespace namespace ON namespace.oid = relation.relnamespace
                JOIN pg_attribute child ON child.attrelid = pc.conrelid
                                        AND child.attnum = ANY (pc.conkey)
                WHERE namespace.nspname = 'public'
                  AND pc.contype = 'f'
                  AND ((relation.relname = 'projects' AND child.attname = 'user_id')
                    OR child.attname = 'project_id')
                """, Integer.class)).isZero();

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO public.credit_events(
                    event_id, user_id, event_type, status, requested_amount,
                    committed_amount, released_amount, balance_snapshot,
                    idempotency_key, description, created_at, updated_at)
                VALUES (?, ?, 'NOT_A_CREDIT_EVENT', 'SETTLED', 1, 1, 0, 0, ?, 'invalid', now(), now())
                """, UUID.randomUUID(), userId, "invalid-" + UUID.randomUUID()))
                .isInstanceOf(RuntimeException.class);
        jdbc.update("""
                INSERT INTO public.credit_events(
                    event_id, user_id, event_type, status, requested_amount,
                    committed_amount, released_amount, balance_snapshot,
                    idempotency_key, description, created_at, updated_at)
                VALUES (?, ?, 'ACCOUNT_WITHDRAWAL', 'SETTLED', 1, 1, 0, 0, ?, 'withdrawal', now(), now())
                """, UUID.randomUUID(), userId, "withdrawal-" + UUID.randomUUID());

        validateAccountMappings();
    }

    private JdbcTemplate jdbc() {
        return new JdbcTemplate(new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
    }

    private void createPreMigrationFixture(JdbcTemplate jdbc) {
        jdbc.execute("""
                CREATE TABLE public.users (
                    id uuid PRIMARY KEY,
                    email varchar(100) NOT NULL UNIQUE,
                    name varchar(50) NOT NULL,
                    profile_image_url text,
                    provider varchar(20) NOT NULL,
                    provider_id varchar(100) NOT NULL,
                    status varchar(20) NOT NULL,
                    grade varchar(20),
                    expired_at timestamp(6),
                    auto_renewal boolean NOT NULL,
                    agree_marketing boolean NOT NULL,
                    last_login_at timestamp(6),
                    created_at timestamp(6) NOT NULL,
                    updated_at timestamp(6) NOT NULL
                )
                """);
        jdbc.execute("CREATE TABLE public.user_roles (user_id uuid NOT NULL, role varchar(20) NOT NULL)");
        jdbc.execute("CREATE TABLE public.projects (project_id uuid PRIMARY KEY, user_id uuid NOT NULL, status varchar(30) NOT NULL)");
        jdbc.execute("""
                CREATE TABLE public.payment_transactions (
                    payment_transaction_id uuid PRIMARY KEY,
                    user_id uuid NOT NULL,
                    status varchar(30) NOT NULL,
                    amount_krw bigint NOT NULL
                )
                """);
        jdbc.execute("""
                CREATE TABLE public.credit_events (
                    event_id uuid PRIMARY KEY,
                    user_id uuid NOT NULL,
                    event_type varchar(30) NOT NULL,
                    status varchar(30) NOT NULL,
                    requested_amount bigint NOT NULL,
                    committed_amount bigint NOT NULL,
                    released_amount bigint NOT NULL,
                    balance_snapshot bigint NOT NULL,
                    idempotency_key varchar(180) NOT NULL,
                    description varchar(255) NOT NULL,
                    created_at timestamp(6) NOT NULL,
                    updated_at timestamp(6) NOT NULL,
                    CONSTRAINT ck_credit_events_type CHECK (
                        event_type IN ('GRANT', 'RESERVATION', 'USE', 'SYSTEM_REFUND', 'PURCHASE_REFUND', 'EXPIRY', 'ADMIN_ADJUSTMENT')
                    )
                )
                """);
        jdbc.execute("""
                CREATE TABLE public.refresh_tokens (
                    id bigint PRIMARY KEY,
                    user_id uuid NOT NULL,
                    family_id uuid NOT NULL,
                    expires_at timestamp(6) NOT NULL,
                    revoked_at timestamp(6)
                )
                """);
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
                    grade, auto_renewal, agree_marketing,
                    created_at, updated_at)
                VALUES (?, ?, 'Existing User', 'google', 'subject-1', 'ACTIVE', 'FREE', false, false, now(), now())
                """, userId, "existing-" + userId + "@example.test");
        jdbc.update("INSERT INTO public.user_roles(user_id, role) VALUES (?, 'USER')", userId);
        jdbc.update("INSERT INTO public.projects(project_id, user_id, status) VALUES (?, ?, 'COMPLETED')", projectId, userId);
        jdbc.update("""
                INSERT INTO public.payment_transactions(payment_transaction_id, user_id, status, amount_krw)
                VALUES (?, ?, 'PAID', 13800)
                """, paymentId, userId);
        jdbc.update("""
                INSERT INTO public.credit_events(
                    event_id, user_id, event_type, status, requested_amount,
                    committed_amount, released_amount, balance_snapshot,
                    idempotency_key, description, created_at, updated_at)
                VALUES (?, ?, 'GRANT', 'SETTLED', 3000, 3000, 0, 3000, ?, 'grant', now(), now())
                """, creditEventId, userId, "grant-" + UUID.randomUUID());
        jdbc.update("INSERT INTO public.refresh_tokens(id, user_id, family_id, expires_at) VALUES (?, ?, ?, now() + interval '7 days')",
                1L, userId, refreshFamilyId);
    }

    private void applySql(String fileName, String containerPath) throws Exception {
        Path sql = Path.of(System.getProperty("user.dir"), "..", "ops", "database", fileName).normalize();
        POSTGRES.copyFileToContainer(MountableFile.forHostPath(sql), containerPath);
        org.testcontainers.containers.Container.ExecResult result = POSTGRES.execInContainer(
                "env", "PGPASSWORD=" + POSTGRES.getPassword(), "psql",
                "-U", POSTGRES.getUsername(), "-d", POSTGRES.getDatabaseName(),
                "--set", "ON_ERROR_STOP=1", "--file", containerPath);
        assertThat(result.getExitCode()).withFailMessage(result.getStderr()).isZero();
    }

    private void validateAccountMappings() {
        LocalContainerEntityManagerFactoryBean factory = new LocalContainerEntityManagerFactoryBean();
        factory.setPersistenceUnitName("account-withdrawal-migration-validation");
        factory.setDataSource(new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setPackagesToScan("com.java.bukae.user.entity.account");
        factory.setJpaPropertyMap(Map.of(
                "hibernate.hbm2ddl.auto", "validate",
                "hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect",
                "hibernate.physical_naming_strategy", "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
        factory.afterPropertiesSet();
        assertThat(factory.getObject()).isNotNull();
        factory.destroy();
    }
}
