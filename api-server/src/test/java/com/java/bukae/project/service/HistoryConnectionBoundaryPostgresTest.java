package com.java.bukae.project.service;

import com.java.bukae.config.JpaConfig;
import com.java.bukae.project.ReferenceAnalysisV2Fixture;
import com.java.bukae.project.repository.CombinedHistoryRowProjection;
import org.springframework.data.domain.PageRequest;
import jakarta.persistence.EntityManager;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicReference;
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
    @Autowired EntityManager entityManager;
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
    void scalarHistorySnapshotReturnsConnectionBeforePresentationMapping() throws SQLException {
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
        assertThat(observed.historySelects).hasValue(5);
        assertThat(statistics.getPrepareStatementCount()).isEqualTo(6);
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

    @Test
    void splitMatchesFallbackAllColumnsForCommittedMixedOwnershipAndRawCategories() throws Exception {
        UUID userId = new TransactionTemplate(transactions).execute(status -> {
            UUID id = user();
            ReferenceCategory category = categories.saveAndFlush(ReferenceCategory.create(id, "mixed", "mixed"));
            ReferenceAnalysis valid = references.saveAndFlush(ReferenceAnalysis.create(id, UUID.randomUUID(),
                    "https://youtu.be/valid", "YOUTUBE", "valid", "valid", null, "mixed-valid", Set.of(category)));
            ReferenceAnalysis invalid = ReferenceAnalysis.create(id, UUID.randomUUID(), "https://youtu.be/invalid",
                    "YOUTUBE", "invalid", "invalid", null, "mixed-invalid", Set.of());
            invalid.authorizeMetadata(1.5, List.of());invalid.markPersisting();invalid.complete(ReferenceAnalysisV2Fixture.result());
            references.saveAndFlush(invalid);
            ReferenceAnalysis foreign = reference(user(), "foreign");
            CommonReferenceAnalysis common = commons.saveAndFlush(CommonReferenceAnalysis.create(id,
                    List.of(valid.getSourceId(), invalid.getSourceId(), foreign.getSourceId()), "mixed", "mixed-common"));
            lineage.saveAllAndFlush(List.of(
                    CommonReferenceAnalysisLineage.of(common.getCommonAnalysisId(), 0, valid.getSourceId(), HistoryItemType.REFERENCE, valid.getReferenceAnalysisId()),
                    CommonReferenceAnalysisLineage.of(common.getCommonAnalysisId(), 1, invalid.getSourceId(), HistoryItemType.REFERENCE, invalid.getReferenceAnalysisId()),
                    CommonReferenceAnalysisLineage.of(common.getCommonAnalysisId(), 2, foreign.getSourceId(), HistoryItemType.REFERENCE, foreign.getReferenceAnalysisId())));
            CommonReferenceAnalysis custom = CommonReferenceAnalysis.createReferenceIdeation(id, List.of(valid.getSourceId()), "mixed-custom");
            custom.replaceCategories(Set.of());commons.saveAndFlush(custom);
            lineage.saveAndFlush(CommonReferenceAnalysisLineage.of(custom.getCommonAnalysisId(),0,valid.getSourceId(),HistoryItemType.REFERENCE,valid.getReferenceAnalysisId()));
            Project project = Project.create(id,"mixed-project");project.updateStatus(ProjectStatus.COMPLETED,ProjectCurrentStep.RESULT);
            UUID generation=UUID.randomUUID();project.captureRetentionSnapshot(generation,ProjectPlatformType.YOUTUBE,generation,
                    ProjectRetentionPlan.BETA,LocalDateTime.of(2026,10,1,0,0),LocalDateTime.of(2026,11,1,0,0));
            project.replaceReferenceCategories(Set.of(category));projects.saveAndFlush(project);
            entityManager.createNativeQuery("ALTER TABLE reference_analyses ALTER COLUMN source_url DROP NOT NULL").executeUpdate();
            entityManager.createNativeQuery("UPDATE reference_analyses SET source_url=NULL WHERE reference_analysis_id=:id")
                    .setParameter("id",invalid.getReferenceAnalysisId()).executeUpdate();
            return id;
        });
        LocalDateTime now=LocalDateTime.of(2026,10,14,0,0);
        for(String sort:List.of("NEWEST","OLDEST")) for(int size:List.of(1,2,3,20)) {
            var pageable=PageRequest.of(0,size);
            var fast=projects.findCombinedHistory(userId,null,sort,false,now,pageable);
            var full=projects.findCombinedHistoryFallback(userId,null,sort,null,null,false,now,pageable);
            assertThat(columns(fast.getContent())).isEqualTo(columns(full.getContent()));
            assertThat(fast.hasNext()).isEqualTo(full.hasNext());
        }
        var rows=projects.findCombinedHistory(userId,null,"NEWEST",false,now,PageRequest.of(0,20)).getContent();
        assertThat(rows).extracting(CombinedHistoryRowProjection::getItemType).contains("PROJECT","REFERENCE","COMMON");
        assertThat(rows.stream().filter(row->row.getCommonPresentationSourceIds()!=null).toList())
                .anySatisfy(row->{assertThat(row.getCommonPresentationSourceIds()).hasSize(2);
                    assertThat(row.getCommonSourceIds()).hasSize(1);assertThat(row.getCommonPresentationSourceUrls()).containsNull();});
    }

    @Test
    void firstPageUsesNewSnapshotTransactionAndBoundaryLookahead() {
        LocalDateTime now = LocalDateTime.of(2026,10,14,0,0);
        for (int total : List.of(0,20,21,40,41)) {
            UUID userId = new TransactionTemplate(transactions).execute(status -> {
                UUID id=user();
                for(int index=0;index<total;index++) reference(id,"boundary-"+index);
                return id;
            });
            new TransactionTemplate(transactions).executeWithoutResult(status -> {
                assertThat(entityManager.createNativeQuery("SELECT current_setting('transaction_isolation')")
                        .getSingleResult()).isEqualTo("read committed");
                var fast=projects.findCombinedHistory(userId,null,"NEWEST",false,now,PageRequest.of(0,20));
                assertThat(fast.getContent()).hasSize(Math.min(20,total));
                assertThat(fast.hasNext()).isEqualTo(total>20);
                assertThat(entityManager.createNativeQuery("SELECT current_setting('transaction_isolation')")
                        .getSingleResult()).isEqualTo("read committed");
            });
        }
    }

    @Test
    void splitSnapshotSurvivesCommittedWriterBetweenKeysAndHydration() throws Exception {
        UUID userId=new TransactionTemplate(transactions).execute(status->{UUID id=user();reference(id,"before");return id;});
        HistoryDataSource observed=(HistoryDataSource)dataSource;
        observed.beforeHydration.set(()->{
            try(var c=dataSource.getConnection();var s=c.prepareStatement("UPDATE reference_analyses SET title='after' WHERE user_id=?")) {
                assertThat(c.getAutoCommit()).isTrue();s.setObject(1,userId);assertThat(s.executeUpdate()).isEqualTo(1);
            } catch(SQLException failure){throw new IllegalStateException(failure);}
        });
        var page=projects.findCombinedHistory(userId,null,"NEWEST",false,LocalDateTime.of(2026,10,14,0,0),PageRequest.of(0,20));
        assertThat(page.getContent()).extracting(CombinedHistoryRowProjection::getReferenceTitle).containsExactly("before");
        assertThat(observed.beforeHydration).hasValue(null);
        var fresh=projects.findCombinedHistory(userId,null,"NEWEST",false,LocalDateTime.of(2026,10,14,0,0),PageRequest.of(0,20));
        assertThat(fresh.getContent()).extracting(CombinedHistoryRowProjection::getReferenceTitle).containsExactly("after");
    }

    private List<List<Object>> columns(List<CombinedHistoryRowProjection> rows) throws Exception {
        var getters=java.util.Arrays.stream(CombinedHistoryRowProjection.class.getMethods())
                .sorted(java.util.Comparator.comparing(java.lang.reflect.Method::getName)).toList();
        List<List<Object>> result=new ArrayList<>();
        for(var row:rows){List<Object> values=new ArrayList<>();for(var getter:getters){Object value=getter.invoke(row);
            values.add(value instanceof Object[] array ? java.util.Arrays.asList(array) : value);}result.add(values);}return result;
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
        final AtomicReference<Runnable> beforeHydration = new AtomicReference<>();
        HistoryDataSource(DataSource source) { super(source); }
        @Override public Connection getConnection() throws SQLException {
            Connection connection = super.getConnection();
            return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class[]{Connection.class},
                    (proxy, method, args) -> {
                        if (method.getName().equals("prepareStatement") && args[0] instanceof String sql
                                && (sql.contains("WITH eligible_keys(") || sql.contains("WITH paged_keys AS MATERIALIZED"))) {
                            assertThat(connection.getAutoCommit()).isFalse();
                            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
                            assertThat(TransactionSynchronizationManager.isCurrentTransactionReadOnly()).isTrue();
                            try (var check = connection.createStatement(); var mode = check.executeQuery(
                                    "SELECT current_setting('transaction_isolation'), current_setting('transaction_read_only')")) {
                                mode.next();
                                assertThat(mode.getString(1)).isEqualTo("repeatable read");
                                assertThat(mode.getString(2)).isEqualTo("on");
                            }
                            historySelects.incrementAndGet();
                            if (sql.contains("WITH paged_keys AS MATERIALIZED")) {
                                Runnable writer = beforeHydration.getAndSet(null);
                                if (writer != null) writer.run();
                            }
                        }
                        try { return method.invoke(connection, args); }
                        catch (InvocationTargetException exception) { throw exception.getCause(); }
                    });
        }
    }
}
