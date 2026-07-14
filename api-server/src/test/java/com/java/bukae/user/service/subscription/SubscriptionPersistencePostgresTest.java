package com.java.bukae.user.service.subscription;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.config.JpaConfig;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.subscription.*;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.credit.CreditBucketRepository;
import com.java.bukae.user.repository.credit.CreditEventRepository;
import com.java.bukae.user.repository.credit.CreditAllocationRepository;
import com.java.bukae.user.entity.credit.CreditEventType;
import com.java.bukae.user.repository.credit.UserCreditRepository;
import com.java.bukae.user.repository.subscription.SubscriptionPeriodRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.billing.CreditPolicyCatalogV1;
import com.java.bukae.user.service.credit.BetaCreditGrantService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("postgres")
@DataJpaTest
@ActiveProfiles("test")
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaConfig.class, ApplicationClockConfig.class, CreditPolicyCatalogV1.class,
        BetaCreditGrantService.class, LocalSubscriptionActivationService.class})
class SubscriptionPersistencePostgresTest {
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
        jdbcTemplate.execute("DROP TABLE IF EXISTS subscription_periods, subscriptions, credit_allocations, credit_events, credit_buckets CASCADE");
        Path phase2b = Path.of(System.getProperty("user.dir"), "src", "test", "resources", "db",
                "credit-policy-v1-phase2b.sql");
        assertThat(executePsql(phase2b, "/tmp/credit-policy-v1-phase2b.sql").getExitCode()).isZero();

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

        assertThat(userCreditRepository.findById(legacyUserId).orElseThrow().getBalance()).isEqualTo(legacyBalance);
        assertThat(creditBucketRepository.findById(legacyBucketId)).isPresent();
        assertThat(creditEventRepository.findById(legacyEventId)).isPresent();
        assertThat(creditEventRepository.countByUserIdAndEventType(legacyUserId, CreditEventType.GRANT)).isEqualTo(1L);
        assertThat(creditAllocationRepository.countByUserId(legacyUserId)).isEqualTo(1L);
        validatePhase3aSchema();

        UUID subscriberId = createUser("subscriber");
        SubscriptionActivationResult result = activationService.activate(subscriberId, ProductCode.PRO_SIX_MONTH);
        assertThat(subscriptionRepository.findById(result.subscription().getSubscriptionId())).isPresent();
        assertThat(periodRepository.findBySubscriptionIdOrderByPeriodIndex(result.subscription().getSubscriptionId()))
                .hasSize(6)
                .allSatisfy(period -> assertThat(period.getStatus()).isEqualTo(SubscriptionPeriodStatus.SCHEDULED));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void database_shouldRejectSecondActiveSubscriptionAndDuplicatePeriodIndex() throws Exception {
        Path phase3a = Path.of(System.getProperty("user.dir"), "..", "ops", "database",
                "2026-07-14-credit-policy-v1-phase3a-subscriptions.sql").normalize();
        assertThat(executePsql(phase3a, "/tmp/credit-policy-v1-phase3a-constraints.sql").getExitCode()).isZero();
        UUID userId = createUser("unique");
        SubscriptionActivationResult active = activationService.activate(userId, ProductCode.PRO_MONTHLY);
        Subscription original = active.subscription();

        Subscription duplicate = Subscription.builder()
                .subscriptionId(UUID.randomUUID()).userId(userId).productCode(ProductCode.PRO_MONTHLY)
                .status(SubscriptionStatus.CANCEL_SCHEDULED)
                .serviceStartAt(original.getServiceStartAt()).serviceEndAt(original.getServiceEndAt())
                .totalPriceKrw(13_800L).monthlyCredits(7_000L).termMonths(1).periodCount(1)
                .refundPerPeriodKrw(13_800L).policyVersion("v1").build();
        assertThatThrownBy(() -> subscriptionRepository.saveAndFlush(duplicate))
                .isInstanceOf(DataIntegrityViolationException.class);

        SubscriptionPeriod first = active.periods().getFirst();
        SubscriptionPeriod duplicatePeriod = SubscriptionPeriod.builder()
                .subscriptionPeriodId(UUID.randomUUID()).subscriptionId(original.getSubscriptionId()).userId(userId)
                .periodIndex(1).periodStartAt(first.getPeriodStartAt()).periodEndAt(first.getPeriodEndAt())
                .status(SubscriptionPeriodStatus.SCHEDULED).creditAmount(7_000L).refundAmountKrw(13_800L).build();
        assertThatThrownBy(() -> periodRepository.saveAndFlush(duplicatePeriod))
                .isInstanceOf(DataIntegrityViolationException.class);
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

    private org.testcontainers.containers.Container.ExecResult executePsql(Path host, String container) throws Exception {
        POSTGRES.copyFileToContainer(MountableFile.forHostPath(host), container);
        List<String> command = new ArrayList<>(List.of(
                "env", "PGPASSWORD=" + POSTGRES.getPassword(), "psql",
                "-U", POSTGRES.getUsername(), "-d", POSTGRES.getDatabaseName(),
                "--set", "ON_ERROR_STOP=1", "--file", container));
        return POSTGRES.execInContainer(command.toArray(String[]::new));
    }
}
