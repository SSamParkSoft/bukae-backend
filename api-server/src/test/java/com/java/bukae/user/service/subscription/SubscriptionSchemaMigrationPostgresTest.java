package com.java.bukae.user.service.subscription;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.config.JpaConfig;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.credit.CreditBucket;
import com.java.bukae.user.entity.credit.CreditEventType;
import com.java.bukae.user.entity.subscription.ProductCode;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionPeriodStatus;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.credit.CreditAllocationRepository;
import com.java.bukae.user.repository.credit.CreditBucketRepository;
import com.java.bukae.user.repository.credit.CreditEventRepository;
import com.java.bukae.user.repository.credit.UserCreditRepository;
import com.java.bukae.user.repository.subscription.SubscriptionPeriodRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.billing.CreditPolicyCatalogV1;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.credit.BetaCreditGrantService;
import com.java.bukae.user.service.credit.CreditExpiryService;
import com.java.bukae.user.service.credit.CreditGrantService;
import com.java.bukae.user.service.credit.CreditLedgerService;
import com.java.bukae.user.service.credit.CreditReservationService;
import com.java.bukae.user.service.payment.ManualSubscriptionRefundAdapter;
import com.java.bukae.user.scheduler.SubscriptionCreditScheduler;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.MountableFile;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("postgres")
@DataJpaTest
@ActiveProfiles("test")
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaConfig.class, ApplicationClockConfig.class, CreditPolicyCatalogV1.class,
        BetaCreditGrantService.class, CreditGrantService.class, CreditReservationService.class,
        CreditExpiryService.class, CreditLedgerService.class, LocalSubscriptionActivationService.class, SubscriptionPeriodGrantItemService.class,
        SubscriptionPeriodGrantService.class,
        SubscriptionCancellationService.class, SubscriptionEndingItemService.class, SubscriptionEndingService.class,
        SubscriptionRefundPolicy.class, SubscriptionRefundTransactionService.class,
        SubscriptionRefundApplicationService.class, ManualSubscriptionRefundAdapter.class,
        SubscriptionRefundReconciliationItemService.class, SubscriptionRefundReconciliationService.class,
        SubscriptionCreditScheduler.class, AccountLifecycleFence.class})
class SubscriptionSchemaMigrationPostgresTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", POSTGRES::getDriverClassName);
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create");
        registry.add("spring.flyway.enabled", () -> "false");
    }

    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired UserRepository userRepository;
    @Autowired UserCreditRepository userCreditRepository;
    @Autowired CreditBucketRepository creditBucketRepository;
    @Autowired CreditEventRepository creditEventRepository;
    @Autowired CreditAllocationRepository creditAllocationRepository;
    @Autowired BetaCreditGrantService betaCreditGrantService;
    @Autowired SubscriptionRepository subscriptionRepository;
    @Autowired SubscriptionPeriodRepository periodRepository;
    @Autowired LocalSubscriptionActivationService activationService;

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void phase2bSchema_shouldUpgradeToPhase3aValidateAndPreserveCreditData() throws Exception {
        jdbcTemplate.execute("DROP TABLE IF EXISTS top_up_purchases, subscription_periods, subscriptions, credit_allocations, credit_events, credit_buckets CASCADE");
        Path phase2b = Path.of(System.getProperty("user.dir"), "src", "test", "resources", "db",
                "credit-policy-v1-phase2b.sql");
        assertThat(executePsql(phase2b, "/tmp/credit-policy-v1-phase2b.sql").getExitCode()).isZero();
        ensureRefundHoldSchema();
        ensureReferenceRecoverySchema();

        UUID legacyUserId = createUser("phase2b");
        betaCreditGrantService.ensureGranted(legacyUserId);
        UUID legacyBucketId = creditBucketRepository.findByGrantKey("beta:v1:" + legacyUserId).orElseThrow().getBucketId();
        UUID legacyEventId = creditEventRepository.findByIdempotencyKey("beta:v1:" + legacyUserId).orElseThrow().getEventId();
        long legacyBalance = userCreditRepository.findById(legacyUserId).orElseThrow().getBalance();

        Path phase3a = Path.of(System.getProperty("user.dir"), "..", "ops", "database",
                "2026-07-14-credit-policy-v1-phase3a-subscriptions.sql").normalize();
        org.testcontainers.containers.Container.ExecResult upgraded = executePsql(
                phase3a, "/tmp/credit-policy-v1-phase3a-subscriptions.sql");
        assertThat(upgraded.getExitCode()).withFailMessage(upgraded.getStderr()).isZero();
        Path phase3c = Path.of(System.getProperty("user.dir"), "..", "ops", "database",
                "2026-07-14-credit-policy-v1-phase3c-top-up.sql").normalize();
        var phase3cResult = executePsql(phase3c, "/tmp/credit-policy-v1-phase3c-top-up.sql");
        assertThat(phase3cResult.getExitCode()).withFailMessage(phase3cResult.getStderr()).isZero();
        Path sagaFix = Path.of(System.getProperty("user.dir"), "..", "ops", "database",
                "2026-07-14-credit-policy-v1-phase3c-refund-saga-fix.sql").normalize();
        var sagaFixResult = executePsql(sagaFix, "/tmp/credit-policy-v1-phase3c-refund-saga-fix.sql");
        assertThat(sagaFixResult.getExitCode()).withFailMessage(sagaFixResult.getStderr()).isZero();
        UUID legacySubscriptionId = UUID.randomUUID();
        UUID legacyPeriodId = UUID.randomUUID();
        LocalDateTime legacyStart = LocalDateTime.now().minusDays(1).truncatedTo(ChronoUnit.MICROS);
        jdbcTemplate.update("""
                INSERT INTO subscriptions (subscription_id,user_id,product_code,status,service_start_at,service_end_at,
                    total_price_krw,monthly_credits,term_months,period_count,refund_per_period_krw,policy_version,
                    version,created_at,updated_at)
                VALUES (?,?, 'PRO_SIX_MONTH','ACTIVE',?,?,41400,7000,6,6,6900,'v1',0,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)
                """, legacySubscriptionId, legacyUserId, legacyStart, legacyStart.plusMonths(6));
        jdbcTemplate.update("""
                INSERT INTO subscription_periods (subscription_period_id,subscription_id,user_id,period_index,
                    period_start_at,period_end_at,status,credit_amount,refund_amount_krw,version,created_at,updated_at)
                VALUES (?,?,?,1,?,?,'GRANTED',7000,6900,0,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)
                """, legacyPeriodId, legacySubscriptionId, legacyUserId, legacyStart, legacyStart.plusMonths(1));
        Path phase3d = Path.of(System.getProperty("user.dir"), "..", "ops", "database",
                "2026-07-14-credit-policy-v1-phase3d-subscription-lifecycle.sql").normalize();
        var phase3dResult = executePsql(phase3d, "/tmp/credit-policy-v1-phase3d-subscription-lifecycle.sql");
        assertThat(phase3dResult.getExitCode()).withFailMessage(phase3dResult.getStderr()).isZero();
        Path renewalSnapshot = Path.of(System.getProperty("user.dir"), "..", "ops", "database",
                "2026-08-24-renewal-snapshot-and-credit-spendability.sql").normalize();
        var renewalSnapshotResult = executePsql(
                renewalSnapshot, "/tmp/renewal-snapshot-and-credit-spendability.sql");
        assertThat(renewalSnapshotResult.getExitCode()).withFailMessage(renewalSnapshotResult.getStderr()).isZero();

        assertThat(userCreditRepository.findById(legacyUserId).orElseThrow().getBalance()).isEqualTo(legacyBalance);
        assertThat(creditBucketRepository.findById(legacyBucketId)).isPresent();
        assertThat(creditEventRepository.findById(legacyEventId)).isPresent();
        assertThat(creditEventRepository.countByUserIdAndEventType(legacyUserId, CreditEventType.GRANT)).isEqualTo(1L);
        assertThat(creditAllocationRepository.countByUserId(legacyUserId)).isEqualTo(1L);
        assertThat(subscriptionRepository.findById(legacySubscriptionId)).isPresent()
                .get().extracting(Subscription::getStatus).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(periodRepository.findById(legacyPeriodId)).isPresent().get().satisfies(period -> {
            assertThat(period.getStatus()).isEqualTo(SubscriptionPeriodStatus.GRANTED);
            assertThat(period.getGrantedAt()).isEqualTo(legacyStart);
        });
        validatePhase3aSchema();

        UUID subscriberId = createUser("subscriber");
        SubscriptionActivationResult result = activationService.activate(subscriberId, ProductCode.PRO_SIX_MONTH);
        assertThat(subscriptionRepository.findById(result.subscription().getSubscriptionId())).isPresent();
        assertThat(periodRepository.findBySubscriptionIdOrderByPeriodIndex(result.subscription().getSubscriptionId()))
                .hasSize(6)
                .allSatisfy(period -> assertThat(period.getStatus()).isEqualTo(SubscriptionPeriodStatus.SCHEDULED));
    }

    private UUID createUser(String prefix) {
        String suffix = UUID.randomUUID().toString();
        return userRepository.saveAndFlush(User.builder()
                .email(prefix + "-" + suffix + "@test.local").name("Subscription Test")
                .provider("test").providerId(suffix).build()).getId();
    }

    private void validatePhase3aSchema() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        LocalContainerEntityManagerFactoryBean factory = new LocalContainerEntityManagerFactoryBean();
        factory.setPersistenceUnitName("phase3a-schema-validation");
        factory.setDataSource(dataSource);
        factory.setPackagesToScan("com.java.bukae.user.entity.credit", "com.java.bukae.user.entity.subscription");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setJpaPropertyMap(Map.of(
                "hibernate.hbm2ddl.auto", "validate",
                "hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect",
                "hibernate.physical_naming_strategy", "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
        factory.afterPropertiesSet();
        assertThat(factory.getObject()).isNotNull();
        factory.destroy();
    }

    private void ensureRefundHoldSchema() {
        jdbcTemplate.execute("ALTER TABLE credit_buckets ADD COLUMN IF NOT EXISTS refund_held_amount bigint NOT NULL DEFAULT 0");
        jdbcTemplate.execute("ALTER TABLE credit_buckets DROP CONSTRAINT IF EXISTS credit_buckets_check, DROP CONSTRAINT IF EXISTS ck_credit_buckets_amounts, DROP CONSTRAINT IF EXISTS ck_credit_buckets_amounts_phase3c");
        jdbcTemplate.execute("ALTER TABLE credit_buckets ADD CONSTRAINT ck_credit_buckets_amounts_phase3c CHECK (granted_amount > 0 AND available_amount >= 0 AND reserved_amount >= 0 AND refund_held_amount >= 0 AND available_amount + reserved_amount + refund_held_amount <= granted_amount)");
    }

    private void ensureReferenceRecoverySchema() {
        jdbcTemplate.execute("ALTER TABLE credit_events ADD COLUMN IF NOT EXISTS reference_recovery_state varchar(32)");
        jdbcTemplate.execute("ALTER TABLE credit_events ADD COLUMN IF NOT EXISTS reference_recovery_claim_token uuid");
        jdbcTemplate.execute("ALTER TABLE credit_events ADD COLUMN IF NOT EXISTS reference_recovery_claimed_at timestamp");
        jdbcTemplate.execute("ALTER TABLE credit_events ADD COLUMN IF NOT EXISTS reference_recovery_attempt_count integer NOT NULL DEFAULT 0");
        jdbcTemplate.execute("ALTER TABLE credit_events ADD COLUMN IF NOT EXISTS reference_recovery_terminal_at timestamp");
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
