package com.java.bukae.project.persistence;

import com.java.bukae.config.JpaConfig;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectPlatformType;
import com.java.bukae.project.entity.ProjectCurrentStep;
import com.java.bukae.project.entity.ProjectRetentionPlan;
import com.java.bukae.project.entity.ProjectRetentionStatus;
import com.java.bukae.project.entity.ProjectStatus;
import com.java.bukae.project.repository.ProjectRetentionPurgeDataRepository;
import com.java.bukae.project.repository.ProjectRetentionPurgeRepository;
import com.java.bukae.project.repository.ProjectRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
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

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("postgres")
@DataJpaTest
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaConfig.class, ProjectRetentionPurgeRepository.class, ProjectRetentionPurgeDataRepository.class})
class ProjectRetentionPurgePostgresTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 7, 26, 9, 0);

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
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private ProjectRepository projectRepository;
    @Autowired private ProjectRetentionPurgeRepository purgeRepository;
    @Autowired private ProjectRetentionPurgeDataRepository purgeDataRepository;

    private ExecutorService executor;

    @BeforeEach
    void setUp() {
        executor = Executors.newFixedThreadPool(2);
        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                entityManager.createNativeQuery("DELETE FROM projects").executeUpdate());
    }

    @AfterEach
    void tearDown() {
        executor.shutdownNow();
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void concurrentClaims_shouldAllowOnlyOneTransactionToLockSameProject() throws Exception {
        Project project = persistExpiredProject();
        CountDownLatch firstClaimed = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        Future<Integer> first = executor.submit(() -> transaction.execute(status -> {
            List<Project> claimed = purgeRepository.findDueForUpdateSkipLocked(
                    NOW, NOW.minusMinutes(10), 20);
            firstClaimed.countDown();
            await(releaseFirst);
            return claimed.size();
        }));
        assertThat(firstClaimed.await(10, TimeUnit.SECONDS)).isTrue();

        Future<Integer> second = executor.submit(() -> transaction.execute(status ->
                purgeRepository.findDueForUpdateSkipLocked(NOW, NOW.minusMinutes(10), 20).size()));

        assertThat(second.get(10, TimeUnit.SECONDS)).isZero();
        releaseFirst.countDown();
        assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo(1);
        assertThat(projectRepository.findById(project.getProjectId())).isPresent();
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void stalePurgingClaim_shouldBeReclaimableAfterCrash() {
        Project project = persistExpiredProject();
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        UUID staleToken = UUID.randomUUID();

        transaction.executeWithoutResult(status -> {
            Project loaded = purgeRepository.findDueForUpdateSkipLocked(
                    NOW, NOW.minusMinutes(10), 20).getFirst();
            loaded.claimRetentionPurge(staleToken, NOW.minusMinutes(11));
            purgeRepository.flush();
        });

        List<Project> reclaimed = transaction.execute(status -> purgeRepository.findDueForUpdateSkipLocked(
                NOW, NOW.minusMinutes(10), 20));

        assertThat(reclaimed).extracting(Project::getProjectId).containsExactly(project.getProjectId());
        assertThat(reclaimed.getFirst().getRetentionStatus()).isEqualTo(ProjectRetentionStatus.PURGING);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void deletingMissingChildRows_shouldBeIdempotent() {
        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                purgeDataRepository.deleteProjectChildren(UUID.randomUUID()));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void purgedTombstone_shouldScrubDisplaySnapshotAndKeepRetentionMetadata() {
        Project project = new TransactionTemplate(transactionManager).execute(status -> {
            Project created = persistExpiredProject();
            created.captureRetentionDisplaySnapshot(
                    "benchmark display",
                    "users/" + created.getUserId() + "/projects/" + created.getProjectId() + "/thumbnail.jpg"
            );
            entityManager.flush();
            return created;
        });

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            Project loaded = purgeRepository.findByIdForUpdate(project.getProjectId()).orElseThrow();
            loaded.redactAsPurged(NOW);
            purgeRepository.flush();
        });

        Project tombstone = projectRepository.findById(project.getProjectId()).orElseThrow();
        assertThat(tombstone.getRetentionStatus()).isEqualTo(ProjectRetentionStatus.PURGED);
        assertThat(tombstone.getRetentionPlan()).isEqualTo(ProjectRetentionPlan.BETA);
        assertThat(tombstone.getRetentionStartedAt()).isNotNull();
        assertThat(tombstone.getRetentionExpiresAt()).isNotNull();
        assertThat(tombstone.getRetentionDisplayMainText()).isNull();
        assertThat(tombstone.getRetentionDisplayThumbnailStorageKey()).isNull();
    }

    private Project persistExpiredProject() {
        Project project = Project.create(UUID.randomUUID(), "purge test");
        project.updateStatus(ProjectStatus.COMPLETED, ProjectCurrentStep.RESULT);
        project.captureRetentionSnapshot(
                UUID.randomUUID(), ProjectPlatformType.YOUTUBE, null, ProjectRetentionPlan.BETA,
                NOW.minusDays(31), NOW.minusDays(1));
        return new TransactionTemplate(transactionManager).execute(status -> {
            entityManager.persist(project);
            entityManager.flush();
            return project;
        });
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("test latch timed out");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("test latch interrupted", exception);
        }
    }
}
