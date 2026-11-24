package com.java.bukae.user.service.plan;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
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
class UnlimitedPlanMigrationPostgresTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");
    private static final String RESET = "2026-09-15-unlimited-plan-reset.sql";
    private static final String ADMIN_ACCESS = "2026-09-22-admin-plan-access.sql";

    @Test
    void resetReplacesRealLegacyBillingSchemaPreservesResultsAndRejectsReplay() throws Exception {
        createOrValidate("create");
        JdbcTemplate jdbc = jdbc();
        restoreLegacyBillingSchema(jdbc);
        UUID userId = UUID.randomUUID();
        UUID subscriptionId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        seedLegacyData(jdbc, userId, subscriptionId, projectId);
        Map<String, Object> identity = jdbc.queryForMap(
                "SELECT id, email, provider, provider_id, status FROM users WHERE id = ?", userId);
        Map<String, Object> project = jdbc.queryForMap("SELECT * FROM projects WHERE project_id = ?", projectId);
        List<Map<String, Object>> retentionColumns = jdbc.queryForList("""
                SELECT column_name, data_type, is_nullable FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name = 'projects' AND column_name LIKE 'retention_%'
                ORDER BY column_name
                """);
        jdbc.execute("""
                CREATE FUNCTION retention_fixture_guard() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN RAISE EXCEPTION 'project retention must not be changed'; END $$
                """);
        jdbc.execute("""
                CREATE TRIGGER retention_fixture_guard BEFORE UPDATE OR DELETE ON projects
                FOR EACH ROW EXECUTE FUNCTION retention_fixture_guard()
                """);

        apply(RESET);
        apply(ADMIN_ACCESS);
        apply(ADMIN_ACCESS);
        apply("2026-09-15-unlimited-plan-verification.sql");


        assertThat(jdbc.queryForMap("SELECT id, email, provider, provider_id, status FROM users WHERE id = ?", userId))
                .isEqualTo(identity);
        assertThat(jdbc.queryForMap("SELECT * FROM projects WHERE project_id = ?", projectId)).isEqualTo(project);
        assertThat(jdbc.queryForList("""
                SELECT column_name, data_type, is_nullable FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name = 'projects' AND column_name LIKE 'retention_%'
                ORDER BY column_name
                """)).isEqualTo(retentionColumns);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pg_trigger WHERE tgname = 'retention_fixture_guard'", Long.class))
                .isEqualTo(1L);
        assertThat(jdbc.queryForMap("SELECT grade, beta_trial_eligible FROM users WHERE id = ?", userId))
                .containsEntry("grade", "FREE").containsEntry("beta_trial_eligible", true);
        for (String table : List.of("subscriptions", "payment_transactions", "billing_checkout_sessions",
                "billing_payment_methods", "billing_renewal_attempts", "billing_webhook_events", "plan_operations")) {
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class)).isZero();
        }
        for (String table : List.of("user_credits", "credit_history", "credit_buckets", "credit_events",
                "credit_allocations", "top_up_purchases", "subscription_periods")) {
            assertThat(jdbc.queryForObject("SELECT to_regclass(?)::text", String.class, "public." + table)).isNull();
        }
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM information_schema.columns WHERE table_schema='public'
                AND table_name IN ('users','subscriptions','billing_renewal_attempts','reference_analyses',
                                   'common_reference_analyses','benchmark_submissions','payment_transactions')
                AND (column_name LIKE '%credit%' OR column_name LIKE '%unlocked%' OR column_name='top_up_purchase_id')
                """, Long.class)).isZero();

        UUID operationId = UUID.randomUUID();
        insertBetaOperation(jdbc, userId, operationId);
        insertAdminOperation(jdbc, userId);
        assertThatThrownBy(() -> insertBetaOperation(jdbc, userId, operationId)).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE plan_operations SET access_basis='PRO'"))
                .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE plan_operations SET operation_type='GENERATION'"))
                .isInstanceOf(RuntimeException.class);
        UUID paidId = UUID.randomUUID();
        insertSubscription(jdbc, userId, paidId);
        assertThatThrownBy(() -> insertSubscription(jdbc, userId, UUID.randomUUID()))
                .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> insertCheckout(jdbc, userId, "TOP_UP_7000", "ONE_TIME_PAYMENT"))
                .isInstanceOf(RuntimeException.class);
        insertCheckout(jdbc, userId, "PRO_MONTHLY", "BILLING_AUTH");

        // Upgrade a real purchased period and a paid receipt. Gift issuance must never
        // rewrite historical dates, payment identity or amount during migration.
        jdbc.update("""
                INSERT INTO payment_transactions(payment_transaction_id,user_id,product_code,status,payment_origin,
                    amount_krw,currency,idempotency_key,payment_reference,subscription_id,paid_at,status_changed_at,version,created_at,updated_at)
                VALUES (?,?,'PRO_MONTHLY','PAID','PG',15900,'KRW',?,?,?,now(),now(),0,now(),now())
                """, UUID.randomUUID(), userId, "pg-order", "pg-reference", paidId);
        var receipt = jdbc.queryForMap("select * from payment_transactions");
        var paidPeriod = jdbc.queryForMap("select * from subscriptions");
        apply("2026-11-24-admin-pro-gifts.sql");
        createOrValidate("validate");
        assertThat(jdbc.queryForMap("select * from payment_transactions")).isEqualTo(receipt);
        var upgradedPeriod = jdbc.queryForMap("select * from subscriptions");
        assertThat(upgradedPeriod).containsEntry("gift_deferred_until", null);
        upgradedPeriod.remove("gift_deferred_until");
        assertThat(upgradedPeriod).isEqualTo(paidPeriod);
        UUID gift = UUID.randomUUID();
        jdbc.update("""
                insert into pro_gift_grants(id,user_id,granted_by,starts_at,ends_at,created_at)
                values (?,?,?,timestamp '2027-01-31',timestamp '2027-02-28',now())
                """, gift, userId, userId);
        assertThatThrownBy(() -> jdbc.update("update plan_operations set access_basis='GIFT' where operation_id=?", operationId))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        jdbc.update("update plan_operations set access_basis='GIFT', gift_grant_id=? where operation_id=?", gift, operationId);
        assertThat(jdbc.queryForMap("select * from payment_transactions")).isEqualTo(receipt);

        var replay = execute(RESET);
        assertThat(replay.getExitCode()).isNotZero();
        assertThat(replay.getStderr()).contains("refusing to reset plan usage");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM plan_operations", Long.class)).isEqualTo(2L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM subscriptions", Long.class)).isEqualTo(1L);
    }

    private void restoreLegacyBillingSchema(JdbcTemplate jdbc) throws Exception {
        jdbc.execute("""
                DROP TABLE billing_webhook_events, billing_renewal_attempts, billing_payment_methods,
                    billing_checkout_sessions, payment_transactions, subscriptions,
                    plan_operations, plan_resource_grants, pro_gift_grants
                """);
        jdbc.execute("ALTER TABLE users RENAME COLUMN beta_trial_eligible TO beta_initial_grant_eligible");
        jdbc.execute("ALTER TABLE account_identity_tombstones ADD COLUMN beta_granted boolean NOT NULL DEFAULT false");
        jdbc.execute("ALTER TABLE benchmark_submissions ADD COLUMN credit_tier varchar(50), ADD COLUMN analysis_credit_cost bigint");
        jdbc.execute("ALTER TABLE reference_analyses ADD COLUMN credit_authorized boolean NOT NULL DEFAULT false, ADD COLUMN prompt_unlocked_at timestamp, ADD COLUMN report_unlocked_at timestamp");
        jdbc.execute("ALTER TABLE common_reference_analyses ADD COLUMN prompt_unlocked_at timestamp, ADD COLUMN report_unlocked_at timestamp");
        jdbc.execute("""
                CREATE TABLE user_credits(user_id uuid PRIMARY KEY, balance bigint NOT NULL DEFAULT 0,
                    last_history_id bigint, version bigint DEFAULT 0, created_at timestamp NOT NULL, updated_at timestamp NOT NULL)
                """);
        jdbc.execute("""
                CREATE TABLE credit_history(id bigserial PRIMARY KEY, user_id uuid NOT NULL, amount bigint NOT NULL,
                    balance_snapshot bigint NOT NULL, type varchar(30) NOT NULL, status varchar(30) NOT NULL,
                    description varchar(255), reference_id uuid, created_at timestamp NOT NULL)
                """);
        for (String file : List.of(
                "2026-07-13-credit-policy-v1-schema.sql",
                "2026-07-14-credit-policy-v1-phase3a-subscriptions.sql",
                "2026-07-14-credit-policy-v1-phase3c-top-up.sql",
                "2026-07-14-credit-policy-v1-phase3c-refund-saga-fix.sql",
                "2026-07-14-credit-policy-v1-phase3d-subscription-lifecycle.sql",
                "2026-07-15-billing-payment-transactions.sql",
                "2026-07-16-billing-transaction-read-model.sql",
                "2026-07-22-toss-payments-sandbox.sql",
                "2026-08-24-renewal-snapshot-and-credit-spendability.sql",
                "2026-09-11-service-pass-7000.sql",
                "2026-09-11-one-time-refund.sql")) apply(file);
    }

    private void seedLegacyData(JdbcTemplate jdbc, UUID userId, UUID subscriptionId, UUID projectId) {
        jdbc.update("""
                INSERT INTO users(id,email,name,provider,provider_id,status,grade,auto_renewal,agree_marketing,
                    beta_initial_grant_eligible,created_at,updated_at)
                VALUES (?,?,'Team Test','google',?,'ACTIVE','PRO',true,false,false,now(),now())
                """, userId, "team-" + userId + "@example.test", userId.toString());
        jdbc.update("""
                INSERT INTO projects(project_id,user_id,status,current_step,history_visibility,
                    retention_purge_attempts,retention_expires_at,created_at,updated_at)
                VALUES (?,?,'COMPLETED','RESULT','VISIBLE',0,TIMESTAMP '2027-01-02 12:30:00',now(),now())
                """, projectId, userId);
        jdbc.update("""
                INSERT INTO subscriptions(subscription_id,user_id,product_code,status,service_start_at,service_end_at,
                    total_price_krw,monthly_credits,term_months,period_count,refund_per_period_krw,policy_version,version,created_at,updated_at)
                VALUES (?,?,'PRO_MONTHLY','ACTIVE',now(),now()+interval '1 month',15900,7000,1,1,15900,'v1',0,now(),now())
                """, subscriptionId, userId);
        jdbc.update("""
                INSERT INTO payment_transactions(payment_transaction_id,user_id,product_code,status,payment_origin,
                    amount_krw,currency,idempotency_key,payment_reference,subscription_id,paid_at,status_changed_at,version,created_at,updated_at)
                VALUES (?,?,'PRO_MONTHLY','PAID','MANUAL_TEST',15900,'KRW',?,?,?,now(),now(),0,now(),now())
                """, UUID.randomUUID(), userId, "paid-" + userId, "manual-" + userId, subscriptionId);
        jdbc.update("INSERT INTO user_credits(user_id,balance,version,created_at,updated_at) VALUES (?,1000,0,now(),now())", userId);
    }

    private void insertBetaOperation(JdbcTemplate jdbc, UUID userId, UUID operationId) {
        jdbc.update("""
                INSERT INTO plan_operations(plan_operation_id,operation_id,user_id,operation_type,resource_type,
                    resource_id,status,access_basis,admitted_at,version)
                VALUES (?,?,?,'REFERENCE_ANALYSIS','REFERENCE_ANALYSIS',?,'IN_FLIGHT','BETA',now(),0)
                """, UUID.randomUUID(), operationId, userId, operationId);
    }

    private void insertAdminOperation(JdbcTemplate jdbc, UUID userId) {
        jdbc.update("""
                INSERT INTO plan_operations(plan_operation_id,operation_id,user_id,operation_type,resource_type,
                    resource_id,status,access_basis,admitted_at,version)
                VALUES (?,?,?,'GENERATION','PROJECT',?,'IN_FLIGHT','ADMIN',now(),0)
                """, UUID.randomUUID(), UUID.randomUUID(), userId, UUID.randomUUID());
    }

    private void insertSubscription(JdbcTemplate jdbc, UUID userId, UUID subscriptionId) {
        jdbc.update("""
                INSERT INTO subscriptions(subscription_id,user_id,product_code,status,service_start_at,service_end_at,
                    total_price_krw,term_months,policy_version,version,created_at,updated_at)
                VALUES (?,?,'PRO_MONTHLY','ACTIVE',now(),now()+interval '1 month',15900,1,'unlimited-v1',0,now(),now())
                """, subscriptionId, userId);
    }

    private void insertCheckout(JdbcTemplate jdbc, UUID userId, String productCode, String flow) {
        jdbc.update("""
                INSERT INTO billing_checkout_sessions(checkout_session_id,user_id,product_code,flow,provider,
                    customer_key,amount_krw,currency,idempotency_key,status,expires_at,version,created_at,updated_at)
                VALUES (?,?,?,?,'TOSS',?,15900,'KRW',?,'CREATED',now()+interval '10 minutes',0,now(),now())
                """, UUID.randomUUID(), userId, productCode, flow, "customer-" + userId, UUID.randomUUID().toString());
    }

    private void createOrValidate(String mode) {
        LocalContainerEntityManagerFactoryBean factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
        factory.setPackagesToScan("com.java.bukae");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setJpaPropertyMap(Map.of(
                "hibernate.hbm2ddl.auto", mode,
                "hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect",
                "hibernate.physical_naming_strategy", "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
        factory.afterPropertiesSet();
        factory.destroy();
    }

    private JdbcTemplate jdbc() {
        return new JdbcTemplate(new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
    }

    private void apply(String file) throws Exception {
        var result = execute(file);
        assertThat(result.getExitCode()).withFailMessage("%s failed: %s", file, result.getStderr()).isZero();
    }

    private org.testcontainers.containers.Container.ExecResult execute(String file) throws Exception {
        Path source = Path.of("..", "ops", "database", file).toAbsolutePath().normalize();
        String target = "/tmp/" + file;
        POSTGRES.copyFileToContainer(MountableFile.forHostPath(source), target);
        return POSTGRES.execInContainer("psql", "-U", POSTGRES.getUsername(), "-d", POSTGRES.getDatabaseName(),
                "-v", "ON_ERROR_STOP=1", "-f", target);
    }
}
