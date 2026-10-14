package com.java.bukae.project.service;

import com.java.bukae.config.JpaConfig;
import com.java.bukae.project.dto.response.ProjectHistoryItemResponse;
import com.java.bukae.project.entity.CommonReferenceAnalysis;
import com.java.bukae.project.entity.CommonReferenceAnalysisLineage;
import com.java.bukae.project.entity.HistoryItemType;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectCurrentStep;
import com.java.bukae.project.entity.ProjectPlatformType;
import com.java.bukae.project.entity.ProjectRetentionPlan;
import com.java.bukae.project.entity.ProjectStatus;
import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.entity.ReferenceCategory;
import com.java.bukae.project.repository.CommonReferenceAnalysisLineageRepository;
import com.java.bukae.project.repository.CommonReferenceAnalysisRepository;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ReferenceAnalysisRepository;
import com.java.bukae.project.repository.ReferenceCategoryRepository;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.repository.account.UserRepository;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

@Tag("postgres")
@DataJpaTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaConfig.class, HistoryService.class, ProjectHistoryItemMapper.class,
        ProjectRetentionFeatureGate.class, CommonReferenceThumbnailAssembler.class,
        HistoryConnectionBoundaryPostgresTest.ConnectionConfiguration.class})
class HistoryConnectionBoundaryPostgresTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    @DynamicPropertySource
    static void postgres(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", POSTGRES::getDriverClassName);
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create");
        registry.add("spring.jpa.properties.hibernate.generate_statistics", () -> "true");
        registry.add("spring.flyway.enabled", () -> "false");
    }

    @Autowired HistoryService historyService;
    @Autowired ProjectRepository projects;
    @Autowired UserRepository users;
    @Autowired ReferenceAnalysisRepository references;
    @Autowired CommonReferenceAnalysisRepository commons;
    @Autowired CommonReferenceAnalysisLineageRepository lineage;
    @Autowired ReferenceCategoryRepository categories;
    @Autowired PlatformTransactionManager transactions;
    @Autowired EntityManagerFactory entityManagerFactory;
    @Autowired DataSource dataSource;
    @MockitoSpyBean CommonReferenceThumbnailAssembler assembler;
    @MockitoSpyBean ProjectHistoryItemMapper projectMapper;

    @BeforeEach
    void installUnmappedHistoryResultVersionColumn() throws SQLException {
        try (var connection = dataSource.getConnection(); var statement = connection.createStatement()) {
            statement.execute("""
                    ALTER TABLE reference_analyses ADD COLUMN IF NOT EXISTS result_schema_version text
                    GENERATED ALWAYS AS (result_payload ->> 'schemaVersion') STORED
                    """);
        }
    }

    @Test
    void scalarHistorySelectIsAutocommitAndReturnsConnectionBeforePresentationMapping() throws SQLException {
        UUID userId = new TransactionTemplate(transactions).execute(status -> {
            UUID id = user();
            ReferenceAnalysis first = reference(id, "first");
            ReferenceAnalysis second = reference(id, "second");
            CommonReferenceAnalysis common = commons.saveAndFlush(CommonReferenceAnalysis.createReferenceIdeation(
                    id, List.of(first.getSourceId(), second.getSourceId()), "connection-common"));
            lineage.saveAllAndFlush(List.of(
                    CommonReferenceAnalysisLineage.of(common.getCommonAnalysisId(), 0, first.getSourceId(),
                            HistoryItemType.REFERENCE, first.getReferenceAnalysisId()),
                    CommonReferenceAnalysisLineage.of(common.getCommonAnalysisId(), 1, second.getSourceId(),
                            HistoryItemType.REFERENCE, second.getReferenceAnalysisId())));
            return id;
        });
        HikariDataSource pool = dataSource.unwrap(HikariDataSource.class);
        AtomicInteger mapped = new AtomicInteger();
        doAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            assertThat(TransactionSynchronizationManager.hasResource(entityManagerFactory)).isFalse();
            assertThat(pool.getHikariPoolMXBean().getActiveConnections()).isZero();
            Object presentation = invocation.callRealMethod();
            mapped.incrementAndGet();
            return presentation;
        }).when(assembler).assembleHistory(any(), any());
        var statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
        HistoryDataSource observed = (HistoryDataSource) dataSource;
        observed.historySelects.set(0);

        var page = historyService.getHistory(userId, null, null, 0, 20);

        assertThat(page.items()).hasSize(3);
        assertThat(page.items().stream().filter(item -> item.common() != null).findFirst().orElseThrow()
                .common().selectedReferences()).hasSize(2);
        assertThat(mapped).hasValue(1);
        assertThat(observed.historySelects).hasValue(1);
        assertThat(statistics.getPrepareStatementCount()).isEqualTo(1);
        assertThat(pool.getHikariPoolMXBean().getActiveConnections()).isZero();
    }

    @Test
    void projectMappingKeepsLazyCategoriesInsideShortReadOnlyTransaction() throws SQLException {
        UUID projectId = new TransactionTemplate(transactions).execute(status -> {
            UUID userId = user();
            ReferenceCategory category = categories.saveAndFlush(ReferenceCategory.create(userId, "category", "category"));
            Project project = Project.create(userId, "project");
            project.updateStatus(ProjectStatus.COMPLETED, ProjectCurrentStep.RESULT);
            UUID generation = UUID.randomUUID();
            project.captureRetentionSnapshot(generation, ProjectPlatformType.YOUTUBE, generation,
                    ProjectRetentionPlan.BETA, LocalDateTime.of(2026, 10, 1, 0, 0),
                    LocalDateTime.of(2026, 11, 1, 0, 0));
            project.replaceReferenceCategories(Set.of(category));
            return projects.saveAndFlush(project).getProjectId();
        });
        UUID userId = new TransactionTemplate(transactions).execute(status -> projects.findById(projectId).orElseThrow().getUserId());
        AtomicInteger mapped = new AtomicInteger();
        doAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            assertThat(TransactionSynchronizationManager.isCurrentTransactionReadOnly()).isTrue();
            ProjectHistoryItemResponse result = (ProjectHistoryItemResponse) invocation.callRealMethod();
            assertThat(result.categoryIds()).hasSize(1);
            assertThat(result.generationRequestId()).isNotNull();
            mapped.incrementAndGet();
            return result;
        }).when(projectMapper).toResponse(any());

        var page = historyService.getHistory(userId, null, null, 0, 20);

        assertThat(page.items()).singleElement().satisfies(item -> {
            assertThat(item.project().projectId()).isEqualTo(projectId);
            assertThat(item.project().categoryIds()).hasSize(1);
        });
        assertThat(mapped).hasValue(1);
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
        assertThat(dataSource.unwrap(HikariDataSource.class).getHikariPoolMXBean().getActiveConnections()).isZero();
    }

    private UUID user() {
        String key = UUID.randomUUID().toString();
        return users.saveAndFlush(User.builder().email("history-connection-" + key + "@example.com")
                .name("history").provider("test").providerId(key).build()).getId();
    }

    private ReferenceAnalysis reference(UUID userId, String key) {
        return references.saveAndFlush(ReferenceAnalysis.create(userId, UUID.randomUUID(), "https://youtu.be/" + key,
                "YOUTUBE", key, key, null, key, Set.of()));
    }

    @TestConfiguration
    static class ConnectionConfiguration {
        @Bean Clock applicationClock() {
            return Clock.fixed(Instant.parse("2026-10-14T00:00:00Z"), ZoneOffset.UTC);
        }
        @Bean static BeanPostProcessor observeConnections() {
            return new BeanPostProcessor() {
                @Override public Object postProcessAfterInitialization(Object bean, String name) {
                    return bean instanceof DataSource source ? new HistoryDataSource(source) : bean;
                }
            };
        }
    }

    static class HistoryDataSource extends DelegatingDataSource {
        final AtomicInteger historySelects = new AtomicInteger();
        HistoryDataSource(DataSource source) { super(source); }
        @Override public Connection getConnection() throws SQLException {
            Connection connection = super.getConnection();
            return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class[]{Connection.class},
                    (proxy, method, args) -> {
                        if (method.getName().equals("prepareStatement") && args[0] instanceof String sql
                                && sql.contains("candidate_keys AS MATERIALIZED")) {
                            assertThat(connection.getAutoCommit()).isTrue();
                            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
                            historySelects.incrementAndGet();
                        }
                        try { return method.invoke(connection, args); }
                        catch (InvocationTargetException exception) { throw exception.getCause(); }
                    });
        }
    }
}
