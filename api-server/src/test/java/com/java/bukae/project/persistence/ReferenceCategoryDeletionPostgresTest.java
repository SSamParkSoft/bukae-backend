package com.java.bukae.project.persistence;

import com.java.bukae.config.JpaConfig;
import com.java.bukae.project.ReferenceAnalysisV3Fixture;
import com.java.bukae.project.entity.CommonReferenceAnalysis;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.entity.ReferenceCategory;
import com.java.bukae.project.repository.CommonReferenceAnalysisRepository;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ReferenceAnalysisRepository;
import com.java.bukae.project.repository.ReferenceCategoryRepository;
import com.java.bukae.project.repository.ReferenceCleanupReceiptRepository;
import com.java.bukae.project.repository.ReferencePromptRepository;
import com.java.bukae.project.service.ReferenceAnalysisDispatchService;
import com.java.bukae.project.service.ReferenceIntelligenceService;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.plan.PlanAccessService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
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
import static org.mockito.Mockito.mock;

@Tag("postgres")
@DataJpaTest
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(JpaConfig.class)
class ReferenceCategoryDeletionPostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    @DynamicPropertySource
    static void postgresProperties(DynamicPropertyRegistry registry) {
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
    @Autowired private ProjectRepository projectRepository;
    @Autowired private ReferenceAnalysisRepository referenceAnalysisRepository;
    @Autowired private CommonReferenceAnalysisRepository commonReferenceAnalysisRepository;
    @Autowired private ReferenceCategoryRepository referenceCategoryRepository;

    @Test
    void deleteCategory_removesOnlyMatchingLinksAndPreservesRowsAndResults() {
        UUID userId = persistUser();
        ReferenceCategory deleted = referenceCategoryRepository.save(
                ReferenceCategory.create(userId, "Deleted", "deleted"));
        ReferenceCategory retained = referenceCategoryRepository.save(
                ReferenceCategory.create(userId, "Retained", "retained"));

        Project project = Project.create(userId, "project");
        project.replaceReferenceCategories(Set.of(deleted, retained));
        projectRepository.save(project);

        ReferenceAnalysis analysis = ReferenceAnalysis.create(
                userId, UUID.randomUUID(), "https://youtu.be/category-delete", "YOUTUBE", "category-delete",
                "analysis", null, "category-delete-" + UUID.randomUUID(), Set.of(deleted, retained));
        analysis.authorizeMetadata(1.5d, List.of());
        analysis.markPersisting();
        Map<String, Object> analysisResult = ReferenceAnalysisV3Fixture.result();
        analysis.complete(analysisResult);
        referenceAnalysisRepository.save(analysis);

        CommonReferenceAnalysis common = CommonReferenceAnalysis.create(
                userId, List.of(analysis.getSourceId()), "common", "common-" + UUID.randomUUID());
        common.replaceCategories(Set.of(deleted, retained));
        common.complete(Map.of("summary", "kept"));
        commonReferenceAnalysisRepository.save(common);
        entityManager.flush();
        entityManager.clear();

        service().deleteCategory(userId, deleted.getCategoryId());
        entityManager.flush();
        entityManager.clear();

        assertThat(referenceCategoryRepository.findById(deleted.getCategoryId())).isEmpty();
        Project savedProject = projectRepository.findById(project.getProjectId()).orElseThrow();
        assertThat(savedProject.getReferenceCategories())
                .extracting(ReferenceCategory::getCategoryId)
                .containsExactly(retained.getCategoryId());
        assertThat(referenceAnalysisRepository.findById(analysis.getReferenceAnalysisId())).get()
                .satisfies(saved -> {
                    assertThat(saved.getCategories()).extracting(ReferenceCategory::getCategoryId)
                            .containsExactly(retained.getCategoryId());
                    assertThat(saved.getResultPayload()).isEqualTo(analysisResult);
                });
        assertThat(commonReferenceAnalysisRepository.findById(common.getCommonAnalysisId())).get()
                .satisfies(saved -> {
                    assertThat(saved.getCategories()).extracting(ReferenceCategory::getCategoryId)
                            .containsExactly(retained.getCategoryId());
                    assertThat(saved.getResultPayload()).containsEntry("summary", "kept");
                });
    }

    private ReferenceIntelligenceService service() {
        return new ReferenceIntelligenceService(
                referenceAnalysisRepository,
                commonReferenceAnalysisRepository,
                mock(ReferencePromptRepository.class),
                referenceCategoryRepository,
                mock(ReferenceCleanupReceiptRepository.class),
                mock(AccountLifecycleFence.class),
                mock(PlanAccessService.class),
                mock(PersistenceTimeBudget.class),
                mock(ReferenceAnalysisDispatchService.class));
    }

    private UUID persistUser() {
        String unique = UUID.randomUUID().toString();
        return userRepository.saveAndFlush(User.builder()
                .email("category-delete-" + unique + "@example.com")
                .name("category-delete")
                .provider("test")
                .providerId("category-delete-" + unique)
                .build()).getId();
    }
}
