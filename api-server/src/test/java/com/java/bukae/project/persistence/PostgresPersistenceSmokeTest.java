package com.java.bukae.project.persistence;

import com.java.bukae.config.JpaConfig;
import com.java.bukae.project.entity.ProjectRuntimeCallbackReceipt;
import com.java.bukae.project.entity.ProjectWorkflowOutbox;
import com.java.bukae.project.entity.ProjectWorkflowOutboxSignalType;
import com.java.bukae.project.repository.ProjectRuntimeCallbackReceiptRepository;
import com.java.bukae.project.repository.ProjectWorkflowOutboxRepository;
import com.java.bukae.user.entity.auth.RefreshToken;
import com.java.bukae.user.repository.auth.RefreshTokenRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("postgres")
@DataJpaTest
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(JpaConfig.class)
class PostgresPersistenceSmokeTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    @DynamicPropertySource
    static void registerPostgresProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", POSTGRES::getDriverClassName);
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create");
        registry.add("spring.flyway.enabled", () -> "false");
    }

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Autowired
    private ProjectWorkflowOutboxRepository projectWorkflowOutboxRepository;

    @Autowired
    private ProjectRuntimeCallbackReceiptRepository projectRuntimeCallbackReceiptRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void refreshToken_shouldRoundTripUuidColumnsAndSupportPessimisticLookup() {
        UUID userId = UUID.randomUUID();
        UUID familyId = UUID.randomUUID();
        RefreshToken token = RefreshToken.issue(
                userId,
                "hash-" + UUID.randomUUID(),
                familyId,
                LocalDateTime.now().plusDays(7),
                "ua-hash",
                "ip-hash"
        );
        refreshTokenRepository.saveAndFlush(token);
        entityManager.clear();

        RefreshToken locked = refreshTokenRepository.findByTokenHashForUpdate(token.getTokenHash())
                .orElseThrow();

        assertThat(locked.getUserId()).isEqualTo(userId);
        assertThat(locked.getFamilyId()).isEqualTo(familyId);

        LocalDateTime revokedAt = postgresTimestamp(LocalDateTime.now());
        int revokedCount = refreshTokenRepository.revokeFamily(familyId, revokedAt);
        refreshTokenRepository.flush();
        entityManager.clear();

        assertThat(revokedCount).isEqualTo(1);
        assertThat(refreshTokenRepository.findByTokenHash(token.getTokenHash()).orElseThrow().getRevokedAt())
                .isEqualTo(revokedAt);
    }

    @Test
    void workflowOutbox_shouldRoundTripJsonbAndEnforceDedupeKey() {
        UUID projectId = UUID.randomUUID();
        String dedupeKey = "project:" + projectId + ":submitBenchmark";
        ProjectWorkflowOutbox outbox = ProjectWorkflowOutbox.pending(
                projectId,
                ProjectWorkflowOutboxSignalType.SUBMIT_BENCHMARK,
                dedupeKey,
                Map.of(
                        "projectId", projectId.toString(),
                        "payload", Map.of("stage", "queued", "percent", 0)
                )
        );
        projectWorkflowOutboxRepository.saveAndFlush(outbox);
        entityManager.clear();

        ProjectWorkflowOutbox locked = projectWorkflowOutboxRepository.findByIdForUpdate(outbox.getOutboxId())
                .orElseThrow();
        Map<?, ?> nestedPayload = (Map<?, ?>) locked.getPayload().get("payload");

        assertThat(locked.getProjectId()).isEqualTo(projectId);
        assertThat(locked.getDedupeKey()).isEqualTo(dedupeKey);
        assertThat(nestedPayload.get("stage")).isEqualTo("queued");

        ProjectWorkflowOutbox duplicate = ProjectWorkflowOutbox.pending(
                projectId,
                ProjectWorkflowOutboxSignalType.SUBMIT_BENCHMARK,
                dedupeKey,
                Map.of("projectId", projectId.toString())
        );

        assertThatThrownBy(() -> projectWorkflowOutboxRepository.saveAndFlush(duplicate))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void runtimeCallbackReceipt_shouldEnforceIdempotencyKey() {
        UUID projectId = UUID.randomUUID();
        String idempotencyKey = "benchmark_complete:" + UUID.randomUUID();
        ProjectRuntimeCallbackReceipt receipt = ProjectRuntimeCallbackReceipt.received(
                projectId,
                "benchmark_complete",
                idempotencyKey,
                "payload-digest",
                Map.of("benchmarkSubmissionId", UUID.randomUUID().toString())
        );
        projectRuntimeCallbackReceiptRepository.saveAndFlush(receipt);
        entityManager.clear();

        assertThat(projectRuntimeCallbackReceiptRepository.existsByIdempotencyKey(idempotencyKey)).isTrue();

        ProjectRuntimeCallbackReceipt duplicate = ProjectRuntimeCallbackReceipt.received(
                projectId,
                "benchmark_complete",
                idempotencyKey,
                "payload-digest",
                Map.of("benchmarkSubmissionId", UUID.randomUUID().toString())
        );

        assertThatThrownBy(() -> projectRuntimeCallbackReceiptRepository.saveAndFlush(duplicate))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private static LocalDateTime postgresTimestamp(LocalDateTime value) {
        return value.truncatedTo(ChronoUnit.MICROS);
    }
}
