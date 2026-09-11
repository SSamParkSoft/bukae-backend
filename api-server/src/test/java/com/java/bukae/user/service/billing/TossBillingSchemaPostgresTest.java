package com.java.bukae.user.service.billing;

import com.java.bukae.ApiServerApplication;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.MountableFile;

import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("postgres")
@Testcontainers(disabledWithoutDocker = true)
class TossBillingSchemaPostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    @Test
    void migrationTwice_preservesLegacyRowsAndEnforcesBillingConstraints() throws Exception {
        try (ConfigurableApplicationContext ignored = startApplication("create")) {
            assertThat(ignored.isActive()).isTrue();
        }

        JdbcTemplate jdbc = jdbc();
        resetTossShape(jdbc);
        UUID userId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();
        seedLegacyPayment(jdbc, userId, paymentId);

        Map<String, Object> legacyUser = jdbc.queryForMap(
                "SELECT id, email, status, provider, provider_id FROM public.users WHERE id = ?", userId);
        Map<String, Object> legacyPayment = jdbc.queryForMap("""
                SELECT payment_transaction_id, user_id, product_code, status, amount_krw,
                       currency, payment_origin, idempotency_key, payment_reference,
                       subscription_id, paid_at, receipt_url, status_changed_at, version
                FROM public.payment_transactions WHERE payment_transaction_id = ?
                """, paymentId);

        org.testcontainers.containers.Container.ExecResult first = executeSql("2026-07-22-toss-payments-sandbox.sql",
                "/tmp/toss-payments-sandbox.sql");
        assertThat(first.getExitCode())
                .withFailMessage("first migration stderr: %s", first.getStderr())
                .isZero();
        org.testcontainers.containers.Container.ExecResult servicePass = executeSql(
                "2026-09-11-service-pass-7000.sql", "/tmp/service-pass-7000.sql");
        assertThat(servicePass.getExitCode())
                .withFailMessage("service-pass migration stderr: %s", servicePass.getStderr())
                .isZero();
        org.testcontainers.containers.Container.ExecResult servicePassVerification = executeSql(
                "2026-09-11-service-pass-7000-verification.sql", "/tmp/service-pass-7000-verification.sql");
        assertThat(servicePassVerification.getExitCode())
                .withFailMessage("service-pass verification stderr: %s", servicePassVerification.getStderr())
                .isZero();
        org.testcontainers.containers.Container.ExecResult renewalSchema = executeSql(
                "2026-08-24-renewal-snapshot-and-credit-spendability.sql",
                "/tmp/renewal-snapshot-and-credit-spendability.sql");
        assertThat(renewalSchema.getExitCode())
                .withFailMessage("renewal schema migration stderr: %s", renewalSchema.getStderr())
                .isZero();

        UUID checkoutId = UUID.randomUUID();
        insertCheckout(jdbc, checkoutId, userId, "checkout-order-1", "same-key");
        assertThatThrownBy(() -> insertCheckout(jdbc, UUID.randomUUID(), userId,
                "checkout-order-2", "same-key"))
                .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> insertCheckout(jdbc, UUID.randomUUID(), userId,
                "checkout-order-1", "different-key"))
                .isInstanceOf(RuntimeException.class);

        UUID subscriptionId = UUID.randomUUID();
        seedSubscription(jdbc, subscriptionId, userId);
        UUID topUpPurchaseId = UUID.randomUUID();
        seedTopUpPurchase(jdbc, topUpPurchaseId, subscriptionId, userId);
        UUID servicePassPurchaseId = UUID.randomUUID();
        seedServicePassPurchase(jdbc, servicePassPurchaseId, userId);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO public.top_up_purchases(
                    purchase_id, user_id, qualifying_subscription_id, status, policy_version,
                    price_krw, credit_amount, idempotency_key, version, created_at, updated_at)
                VALUES (?, ?, ?, 'CREATED', 'v1', 9900, 7000, ?, 0, now(), now())
                """, UUID.randomUUID(), userId, UUID.randomUUID(),
                "service-pass-missing-subscription-" + UUID.randomUUID()))
                .isInstanceOf(RuntimeException.class);

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO public.payment_transactions(
                    payment_transaction_id, user_id, product_code, status, payment_origin,
                    amount_krw, currency, idempotency_key, status_changed_at, version,
                    created_at, updated_at)
                VALUES (?, ?, 'PRO_MONTHLY', 'PAID', 'PG', 13800, 'KRW', ?, now(), 0, now(), now())
                """, UUID.randomUUID(), userId, "invalid-settled-" + UUID.randomUUID()))
                .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO public.payment_transactions(
                    payment_transaction_id, user_id, product_code, status, payment_origin,
                    amount_krw, currency, idempotency_key, status_changed_at, version,
                    created_at, updated_at, subscription_id)
                VALUES (?, ?, 'TOP_UP_7000', 'PAID', 'PG', 10000, 'KRW', ?, now(), 0,
                        now(), now(), ?)
                """, UUID.randomUUID(), userId, "invalid-topup-subscription-" + UUID.randomUUID(),
                subscriptionId))
                .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO public.payment_transactions(
                    payment_transaction_id, user_id, product_code, status, payment_origin,
                    amount_krw, currency, idempotency_key, status_changed_at, version,
                    created_at, updated_at, top_up_purchase_id)
                VALUES (?, ?, 'PRO_MONTHLY', 'PAID', 'PG', 13800, 'KRW', ?, now(), 0,
                        now(), now(), ?)
                """, UUID.randomUUID(), userId, "invalid-pro-topup-" + UUID.randomUUID(), topUpPurchaseId))
                .isInstanceOf(RuntimeException.class);
        UUID servicePassCheckoutId = UUID.randomUUID();
        insertServicePassCheckout(jdbc, servicePassCheckoutId, userId, "service-pass-order-1", "service-pass-key");
        assertThat(jdbc.queryForObject(
                "SELECT product_code FROM public.billing_checkout_sessions WHERE checkout_session_id = ?",
                String.class, servicePassCheckoutId)).isEqualTo("SERVICE_PASS_7000");
        UUID servicePassPaymentId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO public.payment_transactions(
                    payment_transaction_id, user_id, product_code, status, payment_origin,
                    amount_krw, currency, idempotency_key, status_changed_at, version,
                    created_at, updated_at, top_up_purchase_id)
                VALUES (?, ?, 'SERVICE_PASS_7000', 'PAID', 'PG', 9900, 'KRW', ?, now(), 0,
                        now(), now(), ?)
                """, servicePassPaymentId, userId, "valid-service-pass-" + UUID.randomUUID(), servicePassPurchaseId);
        assertThat(jdbc.queryForObject(
                "SELECT product_code FROM public.payment_transactions WHERE payment_transaction_id = ?",
                String.class, servicePassPaymentId)).isEqualTo("SERVICE_PASS_7000");
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO public.payment_transactions(
                    payment_transaction_id, user_id, product_code, status, payment_origin,
                    amount_krw, currency, idempotency_key, status_changed_at, version,
                    created_at, updated_at, subscription_id)
                VALUES (?, ?, 'SERVICE_PASS_7000', 'PAID', 'PG', 9900, 'KRW', ?, now(), 0,
                        now(), now(), ?)
                """, UUID.randomUUID(), userId, "invalid-service-pass-subscription-" + UUID.randomUUID(), subscriptionId))
                .isInstanceOf(RuntimeException.class);

        UUID paymentMethodId = UUID.randomUUID();
        insertPaymentMethod(jdbc, paymentMethodId, userId, checkoutId);
        assertThat(jdbc.queryForObject(
                "SELECT checkout_session_id FROM public.billing_payment_methods WHERE payment_method_id = ?",
                UUID.class, paymentMethodId)).isEqualTo(checkoutId);
        assertThatThrownBy(() -> insertPaymentMethod(jdbc, UUID.randomUUID(), userId, checkoutId))
                .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO public.billing_payment_methods(
                    payment_method_id, user_id, provider, customer_key, billing_key_ciphertext,
                    encryption_key_version, status, active, registered_at, created_at, updated_at, version)
                VALUES (?, ?, 'TOSS', ?, 'v1:encrypted', 1, 'DISABLED', true, now(), now(), now(), 0)
                """, UUID.randomUUID(), userId, "customer-invalid-lifecycle-" + userId))
                .isInstanceOf(RuntimeException.class);

        insertRenewalAttempt(jdbc, subscriptionId, paymentMethodId, "renewal-1", "renewal-order-1");
        assertThatThrownBy(() -> insertRenewalAttempt(
                jdbc, subscriptionId, paymentMethodId, "renewal-1", "renewal-order-2"))
                .isInstanceOf(RuntimeException.class);

        insertWebhook(jdbc, "webhook-dedup-1");
        assertThatThrownBy(() -> insertWebhook(jdbc, "webhook-dedup-1"))
                .isInstanceOf(RuntimeException.class);

        org.testcontainers.containers.Container.ExecResult second = executeSql("2026-07-22-toss-payments-sandbox.sql",
                "/tmp/toss-payments-sandbox.sql");
        assertThat(second.getExitCode())
                .withFailMessage("second migration stderr: %s", second.getStderr())
                .isZero();
        org.testcontainers.containers.Container.ExecResult servicePassAgain = executeSql(
                "2026-09-11-service-pass-7000.sql", "/tmp/service-pass-7000.sql");
        assertThat(servicePassAgain.getExitCode())
                .withFailMessage("second service-pass migration stderr: %s", servicePassAgain.getStderr())
                .isZero();
        org.testcontainers.containers.Container.ExecResult servicePassVerificationAgain = executeSql(
                "2026-09-11-service-pass-7000-verification.sql",
                "/tmp/service-pass-7000-verification.sql");
        assertThat(servicePassVerificationAgain.getExitCode())
                .withFailMessage("second service-pass verification stderr: %s", servicePassVerificationAgain.getStderr())
                .isZero();

        assertThat(jdbc.queryForMap(
                "SELECT id, email, status, provider, provider_id FROM public.users WHERE id = ?", userId))
                .isEqualTo(legacyUser);
        assertThat(jdbc.queryForMap("""
                SELECT payment_transaction_id, user_id, product_code, status, amount_krw,
                       currency, payment_origin, idempotency_key, payment_reference,
                       subscription_id, paid_at, receipt_url, status_changed_at, version
                FROM public.payment_transactions WHERE payment_transaction_id = ?
                """, paymentId)).isEqualTo(legacyPayment);
        assertThat(jdbc.queryForObject(
                "SELECT product_code FROM public.billing_checkout_sessions WHERE checkout_session_id = ?",
                String.class, servicePassCheckoutId)).isEqualTo("SERVICE_PASS_7000");
        assertThat(jdbc.queryForObject(
                "SELECT product_code FROM public.payment_transactions WHERE payment_transaction_id = ?",
                String.class, servicePassPaymentId)).isEqualTo("SERVICE_PASS_7000");

        try (ConfigurableApplicationContext validation = startApplication("validate")) {
            assertThat(validation.isActive()).isTrue();
        }

        org.testcontainers.containers.Container.ExecResult verification = executeSql(
                "2026-07-22-toss-payments-sandbox-verification.sql",
                "/tmp/toss-payments-sandbox-verification.sql");
        assertThat(verification.getExitCode())
                .withFailMessage("verification stderr: %s", verification.getStderr())
                .isZero();
    }

    private ConfigurableApplicationContext startApplication(String ddlMode) {
        var environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource(
                "toss-billing-test-overrides",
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
                        Map.entry("app.observability.retention.enabled", "false"))));
        return new SpringApplicationBuilder(ApiServerApplication.class)
                .environment(environment)
                .profiles("test")
                .run();
    }

    private JdbcTemplate jdbc() {
        return new JdbcTemplate(new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
    }

    private void resetTossShape(JdbcTemplate jdbc) {
        jdbc.execute("DROP TABLE IF EXISTS public.billing_webhook_events CASCADE");
        jdbc.execute("DROP TABLE IF EXISTS public.billing_renewal_attempts CASCADE");
        jdbc.execute("DROP TABLE IF EXISTS public.billing_payment_methods CASCADE");
        jdbc.execute("DROP TABLE IF EXISTS public.billing_checkout_sessions CASCADE");
        jdbc.execute("ALTER TABLE public.payment_transactions DROP CONSTRAINT IF EXISTS "
                + "ck_payment_transactions_settled_entitlement");
        jdbc.execute("ALTER TABLE public.payment_transactions DROP CONSTRAINT IF EXISTS "
                + "uk_payment_transactions_provider_order_id");
        jdbc.execute("ALTER TABLE public.payment_transactions DROP COLUMN IF EXISTS provider_order_id");
        jdbc.execute("ALTER TABLE public.payment_transactions DROP COLUMN IF EXISTS top_up_purchase_id");
    }

    private void seedLegacyPayment(JdbcTemplate jdbc, UUID userId, UUID paymentId) {
        jdbc.update("""
                INSERT INTO public.users(
                    id, email, name, provider, provider_id, status, grade, expired_at,
                    auto_renewal, agree_marketing, beta_initial_grant_eligible,
                    created_at, updated_at)
                VALUES (?, ?, 'Legacy User', 'google', 'legacy-subject', 'ACTIVE',
                        'FREE', NULL, false, false, true, now(), now())
                """, userId, "legacy-" + userId + "@example.test");
        jdbc.update("""
                INSERT INTO public.payment_transactions(
                    payment_transaction_id, user_id, product_code, status, payment_origin,
                    amount_krw, currency, idempotency_key, payment_reference, subscription_id,
                    paid_at, receipt_url, status_changed_at, version, created_at, updated_at)
                VALUES (?, ?, 'PRO_MONTHLY', 'PAID', 'MANUAL_TEST', 13800, 'KRW', ?, ?, NULL,
                        now(), NULL, now(), 0, now(), now())
                """, paymentId, userId, "legacy-payment-" + paymentId, "manual:" + paymentId);
    }

    private void insertCheckout(
            JdbcTemplate jdbc,
            UUID checkoutId,
            UUID userId,
            String providerOrderId,
            String idempotencyKey) {
        jdbc.update("""
                INSERT INTO public.billing_checkout_sessions(
                    checkout_session_id, user_id, product_code, flow, provider, customer_key,
                    provider_order_id, amount_krw, currency, idempotency_key, status,
                    expires_at, version, created_at, updated_at)
                    VALUES (?, ?, 'PRO_MONTHLY', 'BILLING_AUTH', 'TOSS', ?, ?, 13800,
                        'KRW', ?, 'CREATED', now() + interval '10 minutes', 0, now(), now())
                """, checkoutId, userId, "customer-" + userId, providerOrderId, idempotencyKey);
    }

    private void insertServicePassCheckout(
            JdbcTemplate jdbc,
            UUID checkoutId,
            UUID userId,
            String providerOrderId,
            String idempotencyKey) {
        jdbc.update("""
                INSERT INTO public.billing_checkout_sessions(
                    checkout_session_id, user_id, product_code, flow, provider, customer_key,
                    provider_order_id, amount_krw, currency, idempotency_key, status,
                    expires_at, version, created_at, updated_at)
                    VALUES (?, ?, 'SERVICE_PASS_7000', 'ONE_TIME_PAYMENT', 'TOSS', ?, ?, 9900,
                        'KRW', ?, 'CREATED', now() + interval '10 minutes', 0, now(), now())
                """, checkoutId, userId, "customer-" + userId, providerOrderId, idempotencyKey);
    }

    private void insertPaymentMethod(
            JdbcTemplate jdbc, UUID paymentMethodId, UUID userId, UUID checkoutSessionId) {
        jdbc.update("""
                INSERT INTO public.billing_payment_methods(
                    payment_method_id, user_id, provider, customer_key, billing_key_ciphertext,
                    encryption_key_version, status, active, registered_at, created_at, updated_at, version,
                    checkout_session_id)
                VALUES (?, ?, 'TOSS', ?, 'v1:encrypted', 1, 'ACTIVE', true, now(), now(), now(), 0, ?)
                """, paymentMethodId, userId, "customer-" + userId, checkoutSessionId);
    }

    private void seedSubscription(JdbcTemplate jdbc, UUID subscriptionId, UUID userId) {
        jdbc.update("""
                INSERT INTO public.subscriptions(
                    subscription_id, user_id, product_code, status, service_start_at, service_end_at,
                    total_price_krw, monthly_credits, term_months, period_count,
                    refund_per_period_krw, policy_version, version, created_at, updated_at)
                VALUES (?, ?, 'PRO_MONTHLY', 'ACTIVE', now(), now() + interval '1 month',
                        13800, 7000, 1, 1, 13800, 'v1', 0, now(), now())
                """, subscriptionId, userId);
    }

    private void seedTopUpPurchase(JdbcTemplate jdbc, UUID purchaseId, UUID subscriptionId, UUID userId) {
        jdbc.update("""
                INSERT INTO public.top_up_purchases(
                    purchase_id, user_id, qualifying_subscription_id, status, policy_version,
                    price_krw, credit_amount, idempotency_key, version, created_at, updated_at)
                VALUES (?, ?, ?, 'CREATED', 'v1', 10000, 7000, ?, 0, now(), now())
                """, purchaseId, userId, subscriptionId, "topup-seed-" + purchaseId);
    }

    private void seedServicePassPurchase(JdbcTemplate jdbc, UUID purchaseId, UUID userId) {
        jdbc.update("""
                INSERT INTO public.top_up_purchases(
                    purchase_id, user_id, qualifying_subscription_id, status, policy_version,
                    price_krw, credit_amount, idempotency_key, version, created_at, updated_at)
                VALUES (?, ?, NULL, 'CREATED', 'v1', 9900, 7000, ?, 0, now(), now())
                """, purchaseId, userId, "service-pass-seed-" + purchaseId);
    }

    private void insertRenewalAttempt(
            JdbcTemplate jdbc,
            UUID subscriptionId,
            UUID paymentMethodId,
            String logicalKey,
            String providerOrderId) {
        jdbc.update("""
                INSERT INTO public.billing_renewal_attempts(
                    renewal_attempt_id, source_subscription_id, payment_method_id,
                    logical_renewal_key, attempt_number, provider_order_id, original_due_at,
                    status, created_at, updated_at, version)
                VALUES (?, ?, ?, ?, 0, ?, now(), 'PENDING', now(), now(), 0)
                """, UUID.randomUUID(), subscriptionId, paymentMethodId, logicalKey, providerOrderId);
    }

    private void insertWebhook(JdbcTemplate jdbc, String deduplicationKey) {
        jdbc.update("""
                INSERT INTO public.billing_webhook_events(
                    billing_webhook_event_id, provider, deduplication_key, event_type, payload,
                    received_at, processing_status, created_at, updated_at, version)
                VALUES (?, 'TOSS', ?, 'PAYMENT_STATUS_CHANGED', '{}'::jsonb, now(),
                        'RECEIVED', now(), now(), 0)
                """, UUID.randomUUID(), deduplicationKey);
    }

    private org.testcontainers.containers.Container.ExecResult executeSql(
            String fileName, String containerPath) throws Exception {
        Path sql = Path.of(System.getProperty("user.dir"), "..", "ops", "database", fileName)
                .normalize();
        POSTGRES.copyFileToContainer(MountableFile.forHostPath(sql), containerPath);
        return POSTGRES.execInContainer(
                "env", "PGPASSWORD=" + POSTGRES.getPassword(), "psql",
                "-U", POSTGRES.getUsername(), "-d", POSTGRES.getDatabaseName(),
                "--set", "ON_ERROR_STOP=1", "--file", containerPath);
    }
}
