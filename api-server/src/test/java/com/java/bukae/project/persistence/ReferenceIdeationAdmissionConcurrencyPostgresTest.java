package com.java.bukae.project.persistence;

import com.java.bukae.config.JpaConfig;
import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.ideation.CreateReferenceIdeationRequest;
import com.java.bukae.project.ideation.ReferenceIdeationResponse;
import com.java.bukae.project.ideation.ReferenceIdeationContractValidator;
import com.java.bukae.project.ideation.ReferenceIdeationService;
import com.java.bukae.project.repository.CommonReferenceAnalysisDispatchRepository;
import com.java.bukae.project.repository.CommonReferenceAnalysisLineageRepository;
import com.java.bukae.project.repository.CommonReferenceAnalysisRepository;
import com.java.bukae.project.repository.ReferenceAnalysisRepository;
import com.java.bukae.project.service.CommonReferenceAnalysisDispatchService;
import com.java.bukae.project.service.ReferenceThumbnailStorageService;
import com.java.bukae.project.workflow.ProjectWorkflowStartResult;
import com.java.bukae.project.workflow.common.CommonReferenceAnalysisTemporalGateway;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.repository.account.UserRepository;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Production-path admission race: the real Spring proxy and PostgreSQL row
 * lock must make the loser replay the winner rather than raise a unique-key
 * error or create duplicate lineage/dispatch rows.
 */
@Tag("postgres")
@DataJpaTest(showSql = false)
@ActiveProfiles("test")
@Import({JpaConfig.class, ReferenceIdeationService.class, ReferenceIdeationContractValidator.class,
        CommonReferenceAnalysisDispatchService.class})
@Testcontainers
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Timeout(value = 30, unit = TimeUnit.SECONDS)
class ReferenceIdeationAdmissionConcurrencyPostgresTest {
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
        registry.add("spring.task.scheduling.enabled", () -> "false");
        registry.add("app.temporal.enabled", () -> "true");
        registry.add("app.temporal.reference-ideation-enabled", () -> "true");
    }

    @Autowired private UserRepository userRepository;
    @Autowired private ReferenceAnalysisRepository referenceRepository;
    @Autowired private ReferenceIdeationService ideationService;
    @Autowired private CommonReferenceAnalysisRepository commonRepository;
    @Autowired private CommonReferenceAnalysisDispatchRepository dispatchRepository;
    @Autowired private CommonReferenceAnalysisLineageRepository lineageRepository;

    @MockitoBean
    private CommonReferenceAnalysisTemporalGateway temporalGateway;

    @MockitoBean
    private ReferenceThumbnailStorageService thumbnailStorageService;

    @Test
    void same128CharacterKeyAndBodyProduceOneQueuedIdeation() throws Exception {
        User user = userRepository.saveAndFlush(User.builder()
                .email("ideation-race-" + UUID.randomUUID() + "@example.com")
                .name("ideation-race")
                .provider("test")
                .providerId("ideation-race-" + UUID.randomUUID())
                .build());
        ReferenceAnalysis first = completedReference(user.getId(), "race-a");
        ReferenceAnalysis second = completedReference(user.getId(), "race-b");
        CreateReferenceIdeationRequest request = new CreateReferenceIdeationRequest(List.of(
                new CreateReferenceIdeationRequest.SourceSelection(first.getSourceId().toString(), first.getReferenceAnalysisId().toString()),
                new CreateReferenceIdeationRequest.SourceSelection(second.getSourceId().toString(), second.getReferenceAnalysisId().toString())));
        String key = "k".repeat(128);
        given(temporalGateway.startWorkflow(any(), anyString()))
                .willAnswer(invocation -> ProjectWorkflowStartResult.started(
                        invocation.getArgument(1, String.class), "race-run"));

        CyclicBarrier ready = new CyclicBarrier(2);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<ReferenceIdeationResponse> left = executor.submit(() -> admitAfterBarrier(ready, user.getId(), request, key));
            Future<ReferenceIdeationResponse> right = executor.submit(() -> admitAfterBarrier(ready, user.getId(), request, key));
            var leftResponse = left.get(20, TimeUnit.SECONDS);
            var rightResponse = right.get(20, TimeUnit.SECONDS);

            assertThat(leftResponse.referenceIdeationId()).isEqualTo(rightResponse.referenceIdeationId());
            assertThat(leftResponse.status()).isEqualTo(com.java.bukae.project.entity.CommonReferenceAnalysisStatus.QUEUED);
            assertThat(rightResponse.status()).isEqualTo(com.java.bukae.project.entity.CommonReferenceAnalysisStatus.QUEUED);
        }

        assertThat(commonRepository.count()).isEqualTo(1);
        assertThat(dispatchRepository.count()).isEqualTo(1);
        assertThat(lineageRepository.count()).isEqualTo(2);
        verify(temporalGateway, times(1)).startWorkflow(any(), anyString());
    }

    private ReferenceIdeationResponse admitAfterBarrier(
            CyclicBarrier ready, UUID userId, CreateReferenceIdeationRequest request, String key) {
        try {
            ready.await(10, TimeUnit.SECONDS);
            return ideationService.admit(userId, request, key);
        } catch (Exception exception) {
            throw new RuntimeException(exception);
        }
    }

    private ReferenceAnalysis completedReference(UUID userId, String suffix) {
        ReferenceAnalysis analysis = referenceRepository.saveAndFlush(ReferenceAnalysis.create(
                userId, UUID.randomUUID(), "https://example.com/" + suffix, "YOUTUBE", suffix,
                suffix, null, "reference-race-" + suffix + "-" + UUID.randomUUID(), Set.of()));
        analysis.complete(Map.of("videoSummary", Map.of(
                "content", "콘텐츠 " + suffix,
                "flow", "흐름 " + suffix,
                "threeLineSummary", List.of("첫째", "둘째", "셋째"))));
        return referenceRepository.saveAndFlush(analysis);
    }
}
