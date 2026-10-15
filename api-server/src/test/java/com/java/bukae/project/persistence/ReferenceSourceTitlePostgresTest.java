package com.java.bukae.project.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.config.JpaConfig;
import com.java.bukae.project.dto.request.HistoryMutationRequest;
import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.repository.CommonReferenceAnalysisRepository;
import com.java.bukae.project.repository.HistoryMutationOperationRepository;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ReferenceAnalysisRepository;
import com.java.bukae.project.repository.ReferenceCategoryRepository;
import com.java.bukae.project.repository.ReferenceCleanupReceiptRepository;
import com.java.bukae.project.repository.ReferencePromptRepository;
import com.java.bukae.project.service.HistoryMutationService;
import com.java.bukae.project.service.ReferenceAnalysisDispatchService;
import com.java.bukae.project.service.ReferenceIntelligenceService;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.plan.PlanAccessService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

@Tag("postgres")
@DataJpaTest
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(JpaConfig.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class ReferenceSourceTitlePostgresTest {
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

    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private UserRepository users;
    @Autowired private ReferenceAnalysisRepository references;
    @Autowired private CommonReferenceAnalysisRepository common;
    @Autowired private ProjectRepository projects;
    @Autowired private ReferenceCategoryRepository categories;
    @Autowired private HistoryMutationOperationRepository operations;

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void userRenameWinsBothLockOrders(boolean renameFirst) throws Exception {
        var transaction = new TransactionTemplate(transactionManager);
        UUID userId = transaction.execute(status -> users.saveAndFlush(User.builder()
                .email(UUID.randomUUID() + "@example.com").name("title-race")
                .provider("test").providerId(UUID.randomUUID().toString()).build()).getId());
        UUID analysisId = transaction.execute(status -> references.saveAndFlush(ReferenceAnalysis.create(
                userId, UUID.randomUUID(), "https://youtu.be/race", "YOUTUBE", "race",
                null, null, UUID.randomUUID().toString(), Set.of())).getReferenceAnalysisId());
        var metadata = new ReferenceIntelligenceService(references, common,
                mock(ReferencePromptRepository.class), categories, mock(ReferenceCleanupReceiptRepository.class),
                mock(AccountLifecycleFence.class), mock(PlanAccessService.class),
                mock(PersistenceTimeBudget.class), mock(ReferenceAnalysisDispatchService.class));
        var history = new HistoryMutationService(projects, references, common, categories, operations,
                new ObjectMapper().findAndRegisterModules());
        Runnable authorize = () -> metadata.authorizeAfterMetadata(userId, analysisId,
                new BigDecimal("120"), List.of(), "Provider title\noriginal text");
        Runnable rename = () -> history.mutateSingle(userId, "REFERENCE", analysisId.toString(),
                new HistoryMutationRequest("User title", null, null, null), UUID.randomUUID().toString());
        var firstFinished = new CountDownLatch(1);
        var releaseFirst = new CountDownLatch(1);
        var secondStarted = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> transaction.executeWithoutResult(status -> {
                (renameFirst ? rename : authorize).run();
                firstFinished.countDown();
                await(releaseFirst);
            }));
            assertThat(firstFinished.await(10, TimeUnit.SECONDS)).isTrue();
            var second = executor.submit(() -> transaction.executeWithoutResult(status -> {
                secondStarted.countDown();
                (renameFirst ? authorize : rename).run();
            }));
            try {
                assertThat(secondStarted.await(10, TimeUnit.SECONDS)).isTrue();
                assertThatThrownBy(() -> second.get(200, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
            } finally {
                releaseFirst.countDown();
            }
            first.get(10, TimeUnit.SECONDS);
            second.get(10, TimeUnit.SECONDS);
        } finally {
            releaseFirst.countDown();
        }
        String storedTitle = transaction.execute(status -> references.findById(analysisId).orElseThrow().getTitle());
        assertThat(storedTitle).isEqualTo("User title");
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("lock release timed out");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }
}
