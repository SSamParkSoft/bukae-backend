package com.java.bukae.user.service.billing;

import com.java.bukae.user.entity.billing.PaymentTransaction;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.MountableFile;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("postgres")
@Testcontainers(disabledWithoutDocker = true)
class BillingTransactionReadModelPostgresTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    @Test
    void additiveMigrationIsIdempotentPreservesRowsAndPassesHibernateValidate() throws Exception {
        JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
        jdbc.execute("CREATE TABLE users (id uuid PRIMARY KEY)");
        jdbc.execute("CREATE TABLE subscriptions (subscription_id uuid PRIMARY KEY)");
        jdbc.execute("""
                CREATE TABLE public.billing_constraint_name_fixture (
                    id integer PRIMARY KEY,
                    payment_origin varchar(30),
                    currency varchar(3),
                    CONSTRAINT ck_payment_transactions_origin CHECK (id > 0),
                    CONSTRAINT ck_payment_transactions_currency CHECK (id > 0)
                )
                """);

        Path original = Path.of(System.getProperty("user.dir"), "..", "ops", "database",
                "2026-07-15-billing-payment-transactions.sql").normalize();
        assertThat(executePsql(original, "/tmp/payment-transactions.sql").getExitCode()).isZero();

        UUID userId = UUID.randomUUID();
        UUID subscriptionId = UUID.randomUUID();
        UUID transactionId = UUID.randomUUID();
        jdbc.update("INSERT INTO users(id) VALUES (?)", userId);
        jdbc.update("INSERT INTO subscriptions(subscription_id) VALUES (?)", subscriptionId);
        jdbc.update("""
                INSERT INTO payment_transactions(
                    payment_transaction_id,user_id,product_code,status,amount_krw,idempotency_key,
                    payment_reference,subscription_id,paid_at,version,created_at,updated_at)
                VALUES (?, ?, 'PRO_MONTHLY', 'PAID', 13800, ?, ?, ?,
                        TIMESTAMP '2026-07-15 12:30:00', 0,
                        TIMESTAMP '2026-07-15 12:29:00', TIMESTAMP '2026-07-15 12:30:00')
                """, transactionId, userId, "legacy-key", "manual:" + transactionId, subscriptionId);

        Path additive = Path.of(System.getProperty("user.dir"), "..", "ops", "database",
                "2026-07-16-billing-transaction-read-model.sql").normalize();
        assertThat(executePsql(additive, "/tmp/payment-transaction-read-model.sql").getExitCode()).isZero();
        assertThat(executePsql(additive, "/tmp/payment-transaction-read-model.sql").getExitCode()).isZero();
        jdbc.execute("ALTER TABLE payment_transactions ADD COLUMN IF NOT EXISTS provider_order_id varchar(64)");
        jdbc.execute("ALTER TABLE payment_transactions ADD COLUMN IF NOT EXISTS top_up_purchase_id uuid");

        Map<String, Object> row = jdbc.queryForMap("""
                SELECT payment_transaction_id, status, amount_krw, idempotency_key,
                       payment_origin, currency, receipt_url, status_changed_at
                FROM payment_transactions WHERE payment_transaction_id = ?
                """, transactionId);
        assertThat(row.get("payment_transaction_id")).isEqualTo(transactionId);
        assertThat(row.get("status")).isEqualTo("PAID");
        assertThat(row.get("amount_krw")).isEqualTo(13_800L);
        assertThat(row.get("idempotency_key")).isEqualTo("legacy-key");
        assertThat(row.get("payment_origin")).isEqualTo("MANUAL_TEST");
        assertThat(row.get("currency")).isEqualTo("KRW");
        assertThat(row.get("receipt_url")).isNull();
        assertThat(row.get("status_changed_at")).isNotNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payment_transactions", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM pg_constraint
                WHERE conrelid = 'public.payment_transactions'::regclass
                  AND conname IN ('ck_payment_transactions_origin', 'ck_payment_transactions_currency')
                """, Integer.class)).isEqualTo(2);

        assertThatThrownBy(() -> insertTransaction(jdbc, userId, subscriptionId,
                "INVALID", "KRW"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertTransaction(jdbc, userId, subscriptionId,
                "MANUAL_TEST", "USD"))
                .isInstanceOf(DataIntegrityViolationException.class);

        validateHibernateSchema();
    }

    private void insertTransaction(JdbcTemplate jdbc, UUID userId, UUID subscriptionId,
                                   String paymentOrigin, String currency) {
        UUID transactionId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO payment_transactions(
                    payment_transaction_id,user_id,product_code,status,amount_krw,idempotency_key,
                    payment_reference,subscription_id,paid_at,payment_origin,currency,status_changed_at,
                    version,created_at,updated_at)
                VALUES (?, ?, 'PRO_MONTHLY', 'PAID', 13800, ?, ?, ?,
                        TIMESTAMP '2026-07-15 12:30:00', ?, ?, TIMESTAMP '2026-07-15 12:30:00',
                        0, TIMESTAMP '2026-07-15 12:29:00', TIMESTAMP '2026-07-15 12:30:00')
                """, transactionId, userId, "invalid-key-" + transactionId,
                "manual:" + transactionId, subscriptionId, paymentOrigin, currency);
    }

    private void validateHibernateSchema() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        LocalContainerEntityManagerFactoryBean factory = new LocalContainerEntityManagerFactoryBean();
        factory.setPersistenceUnitName("billing-transaction-read-model-validation");
        factory.setDataSource(dataSource);
        factory.setManagedTypes(PersistenceManagedTypes.of(PaymentTransaction.class.getName()));
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setJpaPropertyMap(Map.of(
                "hibernate.hbm2ddl.auto", "validate",
                "hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect",
                "hibernate.physical_naming_strategy", "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
        factory.afterPropertiesSet();
        assertThat(factory.getObject()).isNotNull();
        factory.destroy();
    }

    private org.testcontainers.containers.Container.ExecResult executePsql(Path host, String container) throws Exception {
        POSTGRES.copyFileToContainer(MountableFile.forHostPath(host), container);
        List<String> command = new ArrayList<>(List.of(
                "env", "PGPASSWORD=" + POSTGRES.getPassword(), "psql",
                "-U", POSTGRES.getUsername(), "-d", POSTGRES.getDatabaseName(),
                "--set", "ON_ERROR_STOP=1", "--file", container));
        return POSTGRES.execInContainer(command.toArray(String[]::new));
    }
}
