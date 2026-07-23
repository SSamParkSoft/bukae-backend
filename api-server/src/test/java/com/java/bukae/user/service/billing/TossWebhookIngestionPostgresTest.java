package com.java.bukae.user.service.billing;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.user.repository.billing.BillingCheckoutSessionRepository;
import com.java.bukae.user.repository.billing.BillingWebhookEventRepository;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import com.java.bukae.config.JpaConfig;

@Tag("postgres")
@DataJpaTest
@ActiveProfiles("test")
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(JpaConfig.class)
class TossWebhookIngestionPostgresTest {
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

    @Autowired BillingWebhookEventRepository eventRepository;
    @Autowired BillingCheckoutSessionRepository checkoutSessionRepository;
    @Autowired PlatformTransactionManager transactionManager;

    @Test
    void duplicatePayloadPersistsOnceAndStoresNoRawSecrets() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        TossWebhookIngestionService service = new TossWebhookIngestionService(mapper, eventRepository,
                checkoutSessionRepository, Clock.fixed(Instant.parse("2026-07-23T00:00:00Z"), ZoneOffset.UTC));
        JsonNode payload = mapper.readTree("""
                {"eventType":"BILLING_DELETED","createdAt":"2026-07-23T00:00:00Z",
                 "billingKey":"billing-secret","customerKey":"customer-secret",
                 "reason":"provider removed"}
                """);

        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        TossWebhookIngestionService.IngestionResult first = transaction.execute(status -> service.ingest(
                payload, "transmission-1", "2026-07-23T00:00:00Z", "0"));
        TossWebhookIngestionService.IngestionResult duplicate = transaction.execute(status -> service.ingest(
                payload, "another-transmission", "2026-07-23T00:00:00Z", "0"));

        assertThat(first.duplicate()).isFalse();
        assertThat(duplicate.duplicate()).isTrue();
        assertThat(eventRepository.count()).isEqualTo(1);
        var stored = eventRepository.findAll().getFirst();
        assertThat(stored.getPayload().toString()).doesNotContain("billing-secret", "customer-secret")
                .contains("billingKeyFingerprint", "transmissionTime", "transmissionRetriedCount");
        assertThat(stored.getProcessingStatus()).isEqualTo("RECEIVED");
    }
}
