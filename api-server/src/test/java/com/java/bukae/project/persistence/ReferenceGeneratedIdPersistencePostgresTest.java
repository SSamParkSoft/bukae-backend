package com.java.bukae.project.persistence;

import com.java.bukae.config.JpaConfig;
import com.java.bukae.project.entity.CommonReferenceAnalysis;
import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.entity.ReferenceAnalysisDispatch;
import com.java.bukae.project.entity.ReferenceCategory;
import com.java.bukae.project.entity.ReferencePrompt;
import com.java.bukae.project.entity.ReferencePromptPhase;
import com.java.bukae.project.entity.ReferenceSourceType;
import com.java.bukae.project.repository.CommonReferenceAnalysisRepository;
import com.java.bukae.project.repository.ReferenceAnalysisRepository;
import com.java.bukae.project.repository.ReferenceAnalysisDispatchRepository;
import com.java.bukae.project.repository.ReferenceCategoryRepository;
import com.java.bukae.project.repository.ReferencePromptRepository;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.repository.account.UserRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("postgres")
@DataJpaTest
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(JpaConfig.class)
class ReferenceGeneratedIdPersistencePostgresTest {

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

    @Autowired private EntityManager entityManager;
    @Autowired private UserRepository userRepository;
    @Autowired private ReferenceCategoryRepository referenceCategoryRepository;
    @Autowired private ReferenceAnalysisRepository referenceAnalysisRepository;
    @Autowired private ReferenceAnalysisDispatchRepository referenceAnalysisDispatchRepository;
    @Autowired private CommonReferenceAnalysisRepository commonReferenceAnalysisRepository;
    @Autowired private ReferencePromptRepository referencePromptRepository;

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(value = com.java.bukae.project.entity.ReferenceFailure.class,
            names = {"SOURCE_AGE_RESTRICTED", "SOURCE_ACCESS_RESTRICTED"})
    void restrictionPersistsAndProjects(com.java.bukae.project.entity.ReferenceFailure failure) {
        User user = persistUser("restriction");
        var analysis = ReferenceAnalysis.create(user.getId(), UUID.randomUUID(), "https://youtu.be/restricted",
                "YOUTUBE", "restricted", null, null, UUID.randomUUID().toString(), Set.of());
        analysis.fail(failure);
        var saved = referenceAnalysisRepository.saveAndFlush(analysis);
        entityManager.clear();
        var loaded = referenceAnalysisRepository.findById(saved.getReferenceAnalysisId()).orElseThrow();
        assertThat(loaded.getFailure()).isEqualTo(failure);
        var publicFailure = com.java.bukae.project.dto.response.ReferenceAnalysisResponse.from(loaded).failure();
        assertThat(publicFailure.code()).isEqualTo(failure.name());
        assertThat(publicFailure.retryable()).isFalse();
    }

    @Test
    void referenceCategoryFactory_persistsWithGeneratedUuid() {
        User user = persistUser("category");
        ReferenceCategory saved = referenceCategoryRepository.saveAndFlush(
                ReferenceCategory.create(user.getId(), "촬영 가이드", "촬영 가이드"));

        assertThat(saved.getCategoryId()).isNotNull();
        entityManager.clear();

        assertThat(referenceCategoryRepository.findByCategoryIdAndUserId(saved.getCategoryId(), user.getId()))
                .isPresent()
                .get()
                .extracting(ReferenceCategory::getCategoryId)
                .isEqualTo(saved.getCategoryId());
    }

    @Test
    void referenceAnalysisFactory_persistsWithGeneratedUuidAndCategoryJoin() {
        User user = persistUser("individual");
        ReferenceCategory category = referenceCategoryRepository.saveAndFlush(
                ReferenceCategory.create(user.getId(), "제품 소개", "제품 소개"));
        ReferenceAnalysis saved = referenceAnalysisRepository.saveAndFlush(ReferenceAnalysis.create(
                user.getId(), UUID.randomUUID(), "https://youtu.be/reference-video", "YOUTUBE", "reference-video",
                "reference", null, "individual-idempotency", Set.of(category)));

        assertThat(saved.getReferenceAnalysisId()).isNotNull();
        entityManager.clear();

        ReferenceAnalysis loaded = referenceAnalysisRepository.findById(saved.getReferenceAnalysisId()).orElseThrow();
        assertThat(loaded.getCategories())
                .extracting(ReferenceCategory::getCategoryId)
                .containsExactly(category.getCategoryId());
    }

    @Test
    void commonReferenceAnalysisFactory_persistsWithGeneratedUuidAndSourceIds() {
        User user = persistUser("common");
        List<UUID> sourceIds = List.of(UUID.randomUUID(), UUID.randomUUID());
        CommonReferenceAnalysis saved = commonReferenceAnalysisRepository.saveAndFlush(
                CommonReferenceAnalysis.create(user.getId(), sourceIds, "common", "common-idempotency"));

        assertThat(saved.getCommonAnalysisId()).isNotNull();
        entityManager.clear();

        CommonReferenceAnalysis loaded = commonReferenceAnalysisRepository
                .findByCommonAnalysisIdAndUserId(saved.getCommonAnalysisId(), user.getId())
                .orElseThrow();
        assertThat(loaded.getSourceIds()).containsExactlyElementsOf(sourceIds);
    }

    @Test
    void referencePromptFactory_persistsWithGeneratedUuidAndSourceIdentity() {
        User user = persistUser("prompt");
        UUID sourceId = UUID.randomUUID();
        ReferencePrompt saved = referencePromptRepository.saveAndFlush(ReferencePrompt.create(
                user.getId(), ReferenceSourceType.INDIVIDUAL, sourceId,
                ReferencePromptPhase.PHASE_1, 1, "prompt-idempotency"));

        assertThat(saved.getPromptId()).isNotNull();
        entityManager.clear();

        ReferencePrompt loaded = referencePromptRepository.findByPromptIdAndUserId(saved.getPromptId(), user.getId())
                .orElseThrow();
        assertThat(loaded.getSourceType()).isEqualTo(ReferenceSourceType.INDIVIDUAL);
        assertThat(loaded.getSourceId()).isEqualTo(sourceId);
        assertThat(loaded.getPhase()).isEqualTo(ReferencePromptPhase.PHASE_1);
        assertThat(loaded.getQuestionNumber()).isEqualTo(1);
    }

    @Test
    void referenceAnalysisDispatchFactory_persistsWithGeneratedUuidAndLeaseState() {
        User user = persistUser("dispatch");
        UUID referenceAnalysisId = UUID.randomUUID();
        ReferenceAnalysisDispatch saved = referenceAnalysisDispatchRepository.saveAndFlush(
                ReferenceAnalysisDispatch.pending(
                        referenceAnalysisId,
                        user.getId(),
                        "dispatch-idempotency",
                        "dispatch-request-hash",
                        "reference-analysis:" + referenceAnalysisId,
                        Map.of("schemaVersion", "reference-analysis-pipeline.v1")));

        assertThat(saved.getDispatchId()).isNotNull();
        assertThat(saved.getReferenceAnalysisId()).isEqualTo(referenceAnalysisId);
        entityManager.clear();

        ReferenceAnalysisDispatch loaded = referenceAnalysisDispatchRepository
                .findById(saved.getDispatchId())
                .orElseThrow();
        assertThat(loaded.getStatus().name()).isEqualTo("PENDING");
        assertThat(loaded.getAttemptCount()).isZero();
        assertThat(loaded.getWorkflowInput())
                .containsEntry("schemaVersion", "reference-analysis-pipeline.v1");
    }

    private User persistUser(String suffix) {
        String unique = UUID.randomUUID().toString();
        return userRepository.saveAndFlush(User.builder()
                .email("generated-id-" + suffix + "-" + unique + "@example.com")
                .name("generated-id-test")
                .provider("test")
                .providerId("generated-id-" + unique)
                .build());
    }
}
