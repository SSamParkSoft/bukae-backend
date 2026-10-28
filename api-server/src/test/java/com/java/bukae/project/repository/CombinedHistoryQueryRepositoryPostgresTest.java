package com.java.bukae.project.repository;

import com.java.bukae.config.JpaConfig;
import com.java.bukae.project.ReferenceAnalysisV1Fixture;
import com.java.bukae.project.ReferenceAnalysisV2Fixture;
import com.java.bukae.project.ReferenceAnalysisV3Fixture;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectCurrentStep;
import com.java.bukae.project.entity.ProjectPlatformType;
import com.java.bukae.project.entity.ProjectRetentionPlan;
import com.java.bukae.project.entity.ProjectStatus;
import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.entity.ReferenceCategory;
import com.java.bukae.project.entity.CommonReferenceAnalysis;
import com.java.bukae.project.entity.CommonReferenceAnalysisLineage;
import com.java.bukae.project.entity.HistoryItemType;
import com.java.bukae.project.repository.ReferenceCategoryRepository;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.repository.account.UserRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("postgres")
@DataJpaTest
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(JpaConfig.class)
class CombinedHistoryQueryRepositoryPostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17.6-alpine");

    @DynamicPropertySource
    static void registerPostgresProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", POSTGRES::getDriverClassName);
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create");
        registry.add("spring.jpa.properties.hibernate.generate_statistics", () -> "true");
        registry.add("spring.flyway.enabled", () -> "false");
    }

    @Autowired
    private ProjectRepository projectRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private ReferenceCategoryRepository referenceCategoryRepository;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private CommonReferenceAnalysisRepository commonReferenceAnalysisRepository;
    @Autowired
    private CommonReferenceAnalysisLineageRepository commonReferenceAnalysisLineageRepository;
    @Autowired
    private ReferenceAnalysisRepository referenceAnalysisRepository;

    @BeforeEach
    void installUnmappedHistoryResultVersionColumn() {
        entityManager.createNativeQuery("""
                ALTER TABLE reference_analyses ADD COLUMN IF NOT EXISTS result_schema_version text
                GENERATED ALWAYS AS (result_payload ->> 'schemaVersion') STORED
                """).executeUpdate();
    }

    @Test
    void combinedHistory_tracksRawPayloadVersionChangesAndKeepsNonterminalRows() {
        UUID userId = persistUser();
        ReferenceAnalysis completed = completed(userId, "raw-version", ReferenceAnalysisV3Fixture.result());
        ReferenceAnalysis nonterminal = ReferenceAnalysis.create(
                userId, UUID.randomUUID(), "https://youtu.be/raw-running", "YOUTUBE", "raw-running",
                "running", null, "raw-running", Set.of());
        entityManager.persist(completed);
        entityManager.persist(nonterminal);
        entityManager.flush();
        for (String payload : List.of("{}", "null", "42", "[]", "{\"schemaVersion\":null}",
                "{\"schemaVersion\":\"reference_analysis.v2\"}")) {
            entityManager.createNativeQuery("""
                    UPDATE reference_analyses SET result_payload = CAST(:payload AS jsonb)
                    WHERE reference_analysis_id = :id
                    """).setParameter("payload", payload)
                    .setParameter("id", completed.getReferenceAnalysisId()).executeUpdate();
            entityManager.clear();
            assertThat(findCombinedHistory(userId, null, "NEWEST", false,
                    LocalDateTime.of(2026, 10, 14, 0, 0), PageRequest.of(0, 20)).getContent())
                    .extracting(CombinedHistoryRowProjection::getReferenceAnalysisId)
                    .containsExactly(nonterminal.getReferenceAnalysisId());
        }
        entityManager.createNativeQuery("""
                UPDATE reference_analyses SET result_payload = '{"schemaVersion":"reference_analysis.v3"}'
                WHERE reference_analysis_id = :id
                """).setParameter("id", completed.getReferenceAnalysisId()).executeUpdate();
        entityManager.clear();
        assertThat(findCombinedHistory(userId, null, "NEWEST", false,
                LocalDateTime.of(2026, 10, 14, 0, 0), PageRequest.of(0, 20)).getContent())
                .extracting(CombinedHistoryRowProjection::getReferenceAnalysisId)
                .containsExactlyInAnyOrder(completed.getReferenceAnalysisId(), nonterminal.getReferenceAnalysisId());
    }

    @Test
    void combinedHistory_usesVisibleSizeOffsetAndOnlyOneQuery() {
        UUID userId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.of(2026, 8, 1, 0, 0);
        CombinedHistoryQueryRepository repository = mock(CombinedHistoryQueryRepository.class, CALLS_REAL_METHODS);
        CombinedHistoryRowProjection row = mock(CombinedHistoryRowProjection.class);
        when(row.getHasNext()).thenReturn(true);
        when(repository.findCombinedHistoryPage(userId, null, "NEWEST", null, null, false, now, 20, 40))
                .thenReturn(List.of(row));
        Slice<CombinedHistoryRowProjection> slice = repository.findCombinedHistory(
                userId, null, "NEWEST", false, now, PageRequest.of(2, 20));
        assertThat(slice.hasNext()).isTrue();
        assertThat(slice.hasPrevious()).isTrue();
        verify(repository).findCombinedHistoryPage(userId, null, "NEWEST", null, null, false, now, 20, 40);
        verify(repository).findCombinedHistory(userId, null, "NEWEST", false, now, PageRequest.of(2, 20));
        verify(repository).findCombinedHistory(userId, null, "NEWEST", null, null, false, now, PageRequest.of(2, 20));
        verify(repository).findCombinedHistoryFallback(userId, null, "NEWEST", null, null, false, now, PageRequest.of(2, 20));
        org.mockito.Mockito.verifyNoMoreInteractions(repository);
    }

    @Test
    void combinedHistory_twentyRowBoundariesKeepOffsetsAndNeverIssueCount() {
        LocalDateTime now = LocalDateTime.of(2026, 8, 1, 0, 0);
        for (int total : List.of(0, 20, 21, 40, 41)) {
            UUID userId = persistUser();
            ReferenceCategory category = persistCategory(userId, "boundary-" + total);
            List<UUID> expected = new ArrayList<>();
            for (int index = 0; index < total; index++) {
                ReferenceAnalysis reference = ReferenceAnalysis.create(
                        userId, UUID.randomUUID(), "https://youtu.be/boundary-" + index,
                        "YOUTUBE", "boundary-" + index, "boundary", null,
                        "boundary-" + total + "-" + index, Set.of(category));
                referenceAnalysisRepository.saveAndFlush(reference);
                entityManager.createNativeQuery("UPDATE reference_analyses SET created_at = :createdAt WHERE reference_analysis_id = :id")
                        .setParameter("createdAt", now.plusSeconds(index))
                        .setParameter("id", reference.getReferenceAnalysisId()).executeUpdate();
                expected.add(reference.getReferenceAnalysisId());
            }
            entityManager.clear();
            var statistics = entityManager.getEntityManagerFactory()
                    .unwrap(org.hibernate.SessionFactory.class).getStatistics();
            for (String direction : List.of("OLDEST", "NEWEST")) {
                List<UUID> ordered = "OLDEST".equals(direction) ? expected : expected.reversed();
                for (boolean filtered : List.of(false, true)) {
                    for (int pageIndex = 0; pageIndex <= total / 20 + 1; pageIndex++) {
                        statistics.clear();
                        Slice<CombinedHistoryRowProjection> page = findCombinedHistory(
                                userId, filtered ? "YOUTUBE" : null, direction,
                                filtered ? category.getCategoryId() : null, null, false, now,
                                PageRequest.of(pageIndex, 20));
                        int start = Math.min(total, pageIndex * 20);
                        int end = Math.min(total, start + 20);
                        assertThat(page.getContent()).extracting(CombinedHistoryRowProjection::getItemId)
                                .containsExactlyElementsOf(ordered.subList(start, end));
                        assertThat(page.hasNext()).isEqualTo((pageIndex + 1) * 20 < total);
                        assertThat(page.hasPrevious()).isEqualTo(pageIndex > 0);
                        assertThat(statistics.getPrepareStatementCount()).isEqualTo(1);
                        assertThat(statistics.getQueries()).noneMatch(sql -> sql.toLowerCase().contains("count("));
                    }
                }
            }
        }
    }

    @Test
    void historyAndCombinedHistory_excludeCompletedLegacyV1ButKeepV3AndNonterminal() {
        UUID userId = persistUser();
        ReferenceAnalysis legacy = ReferenceAnalysis.create(
                userId, UUID.randomUUID(), "https://youtu.be/legacy", "YOUTUBE", "legacy",
                "legacy", null, "history-legacy", Set.of());
        legacy.authorizeMetadata(10.0d, List.of());
        legacy.markPersisting();
        legacy.complete(ReferenceAnalysisV1Fixture.result());

        ReferenceAnalysis completedV3 = ReferenceAnalysis.create(
                userId, UUID.randomUUID(), "https://youtu.be/v2", "YOUTUBE", "v2",
                "v2", null, "history-v2", Set.of());
        completedV3.authorizeMetadata(1.5d, List.of());
        completedV3.markPersisting();
        completedV3.complete(ReferenceAnalysisV3Fixture.result());

        ReferenceAnalysis nonterminal = ReferenceAnalysis.create(
                userId, UUID.randomUUID(), "https://youtu.be/queued", "YOUTUBE", "queued",
                "queued", null, "history-queued", Set.of());
        entityManager.persist(legacy);
        entityManager.persist(completedV3);
        entityManager.persist(nonterminal);
        entityManager.flush();
        entityManager.clear();

        Page<ReferenceAnalysis> history = referenceAnalysisRepository.findHistoryCreatedAtDesc(
                userId, null, null, null, PageRequest.of(0, 20));
        assertThat(history.getTotalElements()).isEqualTo(2);
        assertThat(history.getContent())
                .extracting(ReferenceAnalysis::getReferenceAnalysisId)
                .containsExactlyInAnyOrder(completedV3.getReferenceAnalysisId(), nonterminal.getReferenceAnalysisId());

        Slice<CombinedHistoryRowProjection> combined = findCombinedHistory(
                userId, null, "NEWEST", false,
                LocalDateTime.of(2026, 8, 1, 0, 0), PageRequest.of(0, 20));
        assertThat(combined.hasNext()).isFalse();
        assertThat(combined.getContent())
                .extracting(CombinedHistoryRowProjection::getReferenceAnalysisId)
                .containsExactlyInAnyOrder(completedV3.getReferenceAnalysisId(), nonterminal.getReferenceAnalysisId());
    }

    @Test
    void historyAndCombinedHistory_requireV3MarkerAndNestedPayloadForCompletedRows() {
        UUID userId = persistUser();
        ReferenceAnalysis valid = completed(userId, "valid", ReferenceAnalysisV3Fixture.result());
        ReferenceAnalysis nestedV2 = completed(userId, "nested-v2", ReferenceAnalysisV2Fixture.result());
        ReferenceAnalysis nullPayload = completed(userId, "null-payload", null);
        ReferenceAnalysis nullMarker = completed(userId, "null-marker", ReferenceAnalysisV3Fixture.result());
        ReferenceAnalysis nonterminal = ReferenceAnalysis.create(
                userId, UUID.randomUUID(), "https://youtu.be/nonterminal", "YOUTUBE", "nonterminal",
                "nonterminal", null, "history-nonterminal-v3", Set.of());

        entityManager.persist(valid);
        entityManager.persist(nestedV2);
        entityManager.persist(nullPayload);
        entityManager.persist(nullMarker);
        entityManager.persist(nonterminal);
        entityManager.flush();
        entityManager.createNativeQuery("""
                UPDATE reference_analyses
                SET contract_version = NULL
                WHERE reference_analysis_id = :referenceAnalysisId
                """)
                .setParameter("referenceAnalysisId", nullMarker.getReferenceAnalysisId())
                .executeUpdate();
        entityManager.clear();

        Page<ReferenceAnalysis> history = referenceAnalysisRepository.findHistoryCreatedAtDesc(
                userId, null, null, null, PageRequest.of(0, 20));
        assertThat(history.getTotalElements()).isEqualTo(2);
        assertThat(history.getContent())
                .extracting(ReferenceAnalysis::getReferenceAnalysisId)
                .containsExactlyInAnyOrder(valid.getReferenceAnalysisId(), nonterminal.getReferenceAnalysisId());

        Slice<CombinedHistoryRowProjection> combined = findCombinedHistory(
                userId, null, "NEWEST", false,
                LocalDateTime.of(2026, 8, 1, 0, 0), PageRequest.of(0, 20));
        assertThat(combined.hasNext()).isFalse();
        assertThat(combined.getContent())
                .extracting(CombinedHistoryRowProjection::getReferenceAnalysisId)
                .containsExactlyInAnyOrder(valid.getReferenceAnalysisId(), nonterminal.getReferenceAnalysisId());
    }

    private ReferenceAnalysis completed(UUID userId, String key, java.util.Map<String, Object> payload) {
        ReferenceAnalysis analysis = ReferenceAnalysis.create(
                userId, UUID.randomUUID(), "https://youtu.be/" + key, "YOUTUBE", key,
                key, null, "history-" + key, Set.of());
        analysis.authorizeMetadata(1.5d, List.of());
        analysis.markPersisting();
        analysis.complete(payload);
        return analysis;
    }

    @Test
    void nativeHistoryCreatedAtSort_isStableAcrossDirectionsAndPageBoundaries() {
        UUID userId = persistUser();
        ReferenceCategory category = persistCategory(userId, "history-sort");
        LocalDateTime sameCreatedAt = LocalDateTime.of(2026, 8, 1, 12, 0);
        UUID earlier = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID id1 = UUID.fromString("00000000-0000-0000-0000-000000000011");
        UUID id2 = UUID.fromString("00000000-0000-0000-0000-000000000012");
        UUID id3 = UUID.fromString("00000000-0000-0000-0000-000000000013");
        UUID id4 = UUID.fromString("00000000-0000-0000-0000-000000000014");
        UUID later = UUID.fromString("00000000-0000-0000-0000-000000000020");

        persistCompletedV3(userId, earlier, sameCreatedAt.minusHours(1), Set.of());
        persistCompletedV3(userId, id1, sameCreatedAt, Set.of(category));
        persistCompletedV3(userId, id2, sameCreatedAt, Set.of());
        persistCompletedV3(userId, id3, sameCreatedAt, Set.of());
        persistCompletedV3(userId, id4, sameCreatedAt, Set.of());
        persistCompletedV3(userId, later, sameCreatedAt.plusHours(1), Set.of());
        entityManager.flush();
        entityManager.clear();

        Page<ReferenceAnalysis> ascPage0 = referenceAnalysisRepository.findHistoryCreatedAtAsc(
                userId, null, null, null, PageRequest.of(0, 3, Sort.unsorted()));
        Page<ReferenceAnalysis> ascPage1 = referenceAnalysisRepository.findHistoryCreatedAtAsc(
                userId, null, null, null, PageRequest.of(1, 3, Sort.unsorted()));
        Page<ReferenceAnalysis> descPage0 = referenceAnalysisRepository.findHistoryCreatedAtDesc(
                userId, null, null, null, PageRequest.of(0, 3, Sort.unsorted()));
        Page<ReferenceAnalysis> descPage1 = referenceAnalysisRepository.findHistoryCreatedAtDesc(
                userId, null, null, null, PageRequest.of(1, 3, Sort.unsorted()));

        assertThat(ascPage0.getTotalElements()).isEqualTo(6);
        assertThat(ascPage1.getTotalElements()).isEqualTo(6);
        assertThat(descPage0.getTotalElements()).isEqualTo(6);
        assertThat(descPage1.getTotalElements()).isEqualTo(6);
        assertThat(ascPage0.getContent()).extracting(ReferenceAnalysis::getReferenceAnalysisId)
                .containsExactly(earlier, id1, id2);
        assertThat(ascPage1.getContent()).extracting(ReferenceAnalysis::getReferenceAnalysisId)
                .containsExactly(id3, id4, later);
        assertThat(descPage0.getContent()).extracting(ReferenceAnalysis::getReferenceAnalysisId)
                .containsExactly(later, id1, id2);
        assertThat(descPage1.getContent()).extracting(ReferenceAnalysis::getReferenceAnalysisId)
                .containsExactly(id3, id4, earlier);

        List<UUID> ascIds = new ArrayList<>();
        ascIds.addAll(ascPage0.getContent().stream().map(ReferenceAnalysis::getReferenceAnalysisId).toList());
        ascIds.addAll(ascPage1.getContent().stream().map(ReferenceAnalysis::getReferenceAnalysisId).toList());
        List<UUID> descIds = new ArrayList<>();
        descIds.addAll(descPage0.getContent().stream().map(ReferenceAnalysis::getReferenceAnalysisId).toList());
        descIds.addAll(descPage1.getContent().stream().map(ReferenceAnalysis::getReferenceAnalysisId).toList());
        assertThat(ascIds).containsExactly(earlier, id1, id2, id3, id4, later).doesNotHaveDuplicates();
        assertThat(descIds).containsExactly(later, id1, id2, id3, id4, earlier).doesNotHaveDuplicates();

        Page<ReferenceAnalysis> completedOnly = referenceAnalysisRepository.findHistoryCreatedAtAsc(
                userId, "COMPLETED", null, null, PageRequest.of(0, 20, Sort.unsorted()));
        assertThat(completedOnly.getTotalElements()).isEqualTo(6);
        Page<ReferenceAnalysis> categoryFiltered = referenceAnalysisRepository.findHistoryCreatedAtAsc(
                userId, null, category.getCategoryId(), null, PageRequest.of(0, 20, Sort.unsorted()));
        assertThat(categoryFiltered.getTotalElements()).isEqualTo(1);
        assertThat(categoryFiltered.getContent()).extracting(ReferenceAnalysis::getReferenceAnalysisId)
                .containsExactly(id1);
    }

    @Test
    void nativeHistoryPlatformFilter_preservesCountsPagesOwnershipAndAdmissionInBothDirections() {
        UUID owner = persistUser(), otherOwner = persistUser();
        ReferenceCategory category = persistCategory(owner, "platform");
        ReferenceCategory secondCategory = persistCategory(owner, "platform-second");
        LocalDateTime time = LocalDateTime.of(2026, 10, 27, 12, 0);
        List<UUID> expected = new ArrayList<>();
        for (int index = 0; index < 3; index++) {
            UUID id = UUID.randomUUID();
            persistCompletedV3(owner, id, time.plusMinutes(index), Set.of(category, secondCategory));
            expected.add(id);
        }
        // Competing rows must be excluded before LIMIT and COUNT, including legacy contracts.
        UUID instagram = UUID.randomUUID(), tiktok = UUID.randomUUID(), uncategorized = UUID.randomUUID();
        UUID queued = UUID.randomUUID(), legacy = UUID.randomUUID(), invalidPayload = UUID.randomUUID();
        for (UUID id : List.of(instagram, tiktok, queued, legacy, invalidPayload)) {
            persistCompletedV3(owner, id, time.plusMinutes(5), Set.of(category));
        }
        persistCompletedV3(owner, uncategorized, time.plusMinutes(5), Set.of());
        persistCompletedV3(otherOwner, UUID.randomUUID(), time.plusMinutes(5), Set.of());
        entityManager.createNativeQuery("UPDATE reference_analyses SET platform = 'INSTAGRAM' WHERE reference_analysis_id = :id")
                .setParameter("id", instagram).executeUpdate();
        entityManager.createNativeQuery("UPDATE reference_analyses SET platform = 'TIKTOK' WHERE reference_analysis_id = :id")
                .setParameter("id", tiktok).executeUpdate();
        entityManager.createNativeQuery("UPDATE reference_analyses SET status = 'QUEUED' WHERE reference_analysis_id = :id")
                .setParameter("id", queued).executeUpdate();
        entityManager.createNativeQuery("UPDATE reference_analyses SET contract_version = 'reference_analysis.v2' WHERE reference_analysis_id = :id")
                .setParameter("id", legacy).executeUpdate();
        entityManager.createNativeQuery("UPDATE reference_analyses SET result_payload = '{\"schemaVersion\":\"reference_analysis.v2\"}'::jsonb WHERE reference_analysis_id = :id")
                .setParameter("id", invalidPayload).executeUpdate();
        entityManager.clear();
        for (boolean ascending : List.of(true, false)) {
            List<UUID> actual = new ArrayList<>();
            for (int page = 0; page < 2; page++) {
                var request = PageRequest.of(page, 2);
                var result = ascending
                        ? referenceAnalysisRepository.findHistoryCreatedAtAsc(owner, "COMPLETED", category.getCategoryId(), "YOUTUBE", request)
                        : referenceAnalysisRepository.findHistoryCreatedAtDesc(owner, "COMPLETED", category.getCategoryId(), "YOUTUBE", request);
                assertThat(result.getTotalElements()).isEqualTo(3);
                assertThat(result.getTotalPages()).isEqualTo(2);
                assertThat(result.hasNext()).isEqualTo(page == 0);
                actual.addAll(result.getContent().stream().map(ReferenceAnalysis::getReferenceAnalysisId).toList());
            }
            assertThat(actual).containsExactlyElementsOf(ascending ? expected : expected.reversed());
        }
        for (String platform : List.of("INSTAGRAM", "TIKTOK")) {
            var result = referenceAnalysisRepository.findHistoryCreatedAtDesc(owner, null, null, platform, PageRequest.of(0, 1));
            assertThat(result.getTotalElements()).isEqualTo(1);
            assertThat(result.getContent()).extracting(ReferenceAnalysis::getPlatform).containsExactly(platform);
        }
        var empty = referenceAnalysisRepository.findHistoryCreatedAtAsc(otherOwner, null, null, "INSTAGRAM", PageRequest.of(0, 1));
        assertThat(empty.getTotalElements()).isZero();
        assertThat(empty.getContent()).isEmpty();
        var unfiltered = referenceAnalysisRepository.findHistoryCreatedAtAsc(owner, null, null, null, PageRequest.of(0, 2));
        assertThat(unfiltered.getTotalElements()).isEqualTo(7);
        var youtube = referenceAnalysisRepository.findHistoryCreatedAtAsc(owner, null, null, "YOUTUBE", PageRequest.of(0, 2));
        assertThat(youtube.getTotalElements()).isEqualTo(5);
    }

    private void persistCompletedV3(
            UUID userId,
            UUID referenceAnalysisId,
            LocalDateTime createdAt,
            Set<ReferenceCategory> categories
    ) {
        ReferenceAnalysis analysis = ReferenceAnalysis.create(
                userId,
                UUID.randomUUID(),
                "https://youtu.be/sort-" + referenceAnalysisId,
                "YOUTUBE",
                "sort-" + referenceAnalysisId,
                "sort-" + referenceAnalysisId,
                null,
                "history-sort-" + referenceAnalysisId,
                categories);
        analysis.authorizeMetadata(1.5d, List.of());
        analysis.markPersisting();
        analysis.complete(ReferenceAnalysisV3Fixture.result());
        entityManager.persist(analysis);
        entityManager.flush();
        entityManager.createNativeQuery("""
                DELETE FROM reference_analysis_categories
                WHERE reference_analysis_id = :generatedId
                """)
                .setParameter("generatedId", analysis.getReferenceAnalysisId())
                .executeUpdate();
        entityManager.createNativeQuery("""
                UPDATE reference_analyses
                SET reference_analysis_id = :referenceAnalysisId,
                    created_at = :createdAt,
                    updated_at = :createdAt
                WHERE reference_analysis_id = :generatedId
                """)
                .setParameter("referenceAnalysisId", referenceAnalysisId)
                .setParameter("createdAt", createdAt)
                .setParameter("generatedId", analysis.getReferenceAnalysisId())
                .executeUpdate();
        for (ReferenceCategory category : categories) {
            entityManager.createNativeQuery("""
                    INSERT INTO reference_analysis_categories(category_id, reference_analysis_id)
                    VALUES (:categoryId, :referenceAnalysisId)
                    """)
                    .setParameter("categoryId", category.getCategoryId())
                    .setParameter("referenceAnalysisId", referenceAnalysisId)
                    .executeUpdate();
        }
    }

    @Test
    void combinedHistory_shouldUseGlobalUnionPaginationAndOneDistinctReferenceRow() {
        UUID userId = persistUser();
        LocalDateTime projectStartedAt = LocalDateTime.of(2026, 7, 25, 9, 0);
        UUID projectGenerationId = UUID.randomUUID();
        Project project = Project.create(userId, "project-history");
        project.updateStatus(ProjectStatus.COMPLETED, ProjectCurrentStep.RESULT);
        project.capturePlatformSnapshot(ProjectPlatformType.YOUTUBE);
        project.captureRetentionSnapshot(
                projectGenerationId,
                ProjectPlatformType.YOUTUBE,
                projectGenerationId,
                ProjectRetentionPlan.BETA,
                projectStartedAt,
                projectStartedAt.plusDays(30));
        projectRepository.saveAndFlush(project);

        ReferenceCategory firstCategory = persistCategory(userId, "first");
        ReferenceCategory secondCategory = persistCategory(userId, "second");
        project.replaceReferenceCategories(Set.of(firstCategory));
        projectRepository.saveAndFlush(project);
        ReferenceAnalysis reference = ReferenceAnalysis.create(
                userId,
                UUID.randomUUID(),
                "https://youtu.be/reference",
                "YOUTUBE",
                "video-1",
                "reference-history",
                null,
                "history-reference-1",
                Set.of(secondCategory, firstCategory));
        ReferenceAnalysis otherReference = ReferenceAnalysis.create(
                userId,
                UUID.randomUUID(),
                "https://www.instagram.com/reel/reference",
                "INSTAGRAM",
                "reel-1",
                "other-reference",
                null,
                "history-reference-2",
                Set.of());
        entityManager.persist(reference);
        entityManager.persist(otherReference);
        entityManager.flush();
        entityManager.createNativeQuery("""
                UPDATE reference_analyses
                SET created_at = CASE WHEN reference_analysis_id = :referenceId
                                      THEN TIMESTAMP '2026-07-26 09:00:00'
                                      ELSE TIMESTAMP '2026-07-27 09:00:00' END,
                    updated_at = created_at
                WHERE reference_analysis_id IN (:referenceId, :otherReferenceId)
                """)
                .setParameter("referenceId", reference.getReferenceAnalysisId())
                .setParameter("otherReferenceId", otherReference.getReferenceAnalysisId())
                .executeUpdate();
        entityManager.clear();

        Slice<CombinedHistoryRowProjection> page = findCombinedHistory(
                userId,
                null,
                "NEWEST",
                false,
                LocalDateTime.of(2026, 8, 1, 0, 0),
                PageRequest.of(0, 2));

        assertThat(page.hasNext()).isTrue();
        assertThat(page.getContent()).hasSize(2);
        CombinedHistoryRowProjection newestReference = page.getContent().getFirst();
        assertThat(newestReference.getItemType()).isEqualTo("REFERENCE");
        assertThat(newestReference.getReferenceAnalysisId()).isEqualTo(otherReference.getReferenceAnalysisId());

        Slice<CombinedHistoryRowProjection> secondPage = findCombinedHistory(
                userId,
                null,
                "NEWEST",
                false,
                LocalDateTime.of(2026, 8, 1, 0, 0),
                PageRequest.of(1, 2));
        assertThat(secondPage.hasNext()).isFalse();
        assertThat(secondPage.getContent()).hasSize(1);

        CombinedHistoryRowProjection referenceRow = findReference(page, secondPage, reference.getReferenceAnalysisId());
        assertThat(referenceRow.getCategoryIds())
                .containsExactlyInAnyOrder(firstCategory.getCategoryId(), secondCategory.getCategoryId());

        Slice<CombinedHistoryRowProjection> youtubeOnly = findCombinedHistory(
                userId,
                "YOUTUBE",
                "OLDEST",
                false,
                LocalDateTime.of(2026, 8, 1, 0, 0),
                PageRequest.of(0, 20));
        assertThat(youtubeOnly.hasNext()).isFalse();
        assertThat(youtubeOnly.getContent())
                .extracting(CombinedHistoryRowProjection::getItemType)
                .containsExactly("PROJECT", "REFERENCE");

        Slice<CombinedHistoryRowProjection> referencePage = findCombinedHistory(
                userId, null, "NEWEST", null, "REFERENCE", false,
                LocalDateTime.of(2026, 8, 1, 0, 0), PageRequest.of(0, 1));
        assertThat(referencePage.hasNext()).isTrue();
        assertThat(referencePage.getContent()).singleElement()
                .extracting(CombinedHistoryRowProjection::getItemType).isEqualTo("REFERENCE");

        Slice<CombinedHistoryRowProjection> filteredReferencePage = findCombinedHistory(
                userId, "YOUTUBE", "NEWEST", firstCategory.getCategoryId(), "REFERENCE", false,
                LocalDateTime.of(2026, 8, 1, 0, 0), PageRequest.of(0, 20));
        assertThat(filteredReferencePage.hasNext()).isFalse();
        assertThat(filteredReferencePage.getContent()).singleElement()
                .extracting(CombinedHistoryRowProjection::getReferenceAnalysisId)
                .isEqualTo(reference.getReferenceAnalysisId());

        Slice<CombinedHistoryRowProjection> filteredProjectPage = findCombinedHistory(
                userId, "YOUTUBE", "NEWEST", firstCategory.getCategoryId(), "PROJECT", false,
                LocalDateTime.of(2026, 8, 1, 0, 0), PageRequest.of(0, 20));
        assertThat(filteredProjectPage.hasNext()).isFalse();
        assertThat(filteredProjectPage.getContent()).singleElement().satisfies(row -> {
            assertThat(row.getProjectId()).isEqualTo(project.getProjectId());
            assertThat(row.getCategoryIds()).containsExactly(firstCategory.getCategoryId());
        });

        CommonReferenceAnalysis common = CommonReferenceAnalysis.createReferenceIdeation(
                userId, List.of(reference.getSourceId()), "paged-common");
        commonReferenceAnalysisRepository.saveAndFlush(common);
        commonReferenceAnalysisLineageRepository.saveAndFlush(CommonReferenceAnalysisLineage.of(
                common.getCommonAnalysisId(), 0, reference.getSourceId(), HistoryItemType.REFERENCE,
                reference.getReferenceAnalysisId()));
        entityManager.createNativeQuery("""
                UPDATE common_reference_analyses SET created_at = TIMESTAMP '2026-07-27 09:00:00'
                WHERE common_analysis_id = :commonId
                """).setParameter("commonId", common.getCommonAnalysisId()).executeUpdate();
        entityManager.clear();

        for (String direction : List.of("NEWEST", "OLDEST")) {
            List<UUID> pagedIds = new ArrayList<>();
            for (int pageIndex = 0; pageIndex < 4; pageIndex++) {
                Slice<CombinedHistoryRowProjection> single = findCombinedHistory(
                        userId, null, direction, false, LocalDateTime.of(2026, 8, 1, 0, 0),
                        PageRequest.of(pageIndex, 1));
                assertThat(single.hasNext()).isEqualTo(pageIndex < 3);
                assertThat(single.getContent()).hasSize(1);
                pagedIds.add(single.getContent().getFirst().getItemId());
            }
            assertThat(pagedIds).containsExactlyElementsOf("NEWEST".equals(direction)
                    ? List.of(common.getCommonAnalysisId(), otherReference.getReferenceAnalysisId(),
                            reference.getReferenceAnalysisId(), project.getProjectId())
                    : List.of(project.getProjectId(), reference.getReferenceAnalysisId(),
                            common.getCommonAnalysisId(), otherReference.getReferenceAnalysisId()));
            Slice<CombinedHistoryRowProjection> beyondLast = findCombinedHistory(
                    userId, null, direction, false, LocalDateTime.of(2026, 8, 1, 0, 0),
                    PageRequest.of(4, 1));
            assertThat(beyondLast.getContent()).isEmpty();
            assertThat(beyondLast.hasNext()).isFalse();
        }
    }

    @Test
    void combinedHistory_filtersBeforePagingAndMatchesPlatformAndCategoryAcrossEligibleLeaves() {
        UUID userId = persistUser();
        ReferenceCategory category = persistCategory(userId, "eligible-page");
        ReferenceAnalysis categorized = ReferenceAnalysis.create(
                userId, UUID.randomUUID(), "https://youtu.be/eligible", "YOUTUBE", "eligible",
                "categorized", null, "eligible-page-category", Set.of(category));
        ReferenceAnalysis instagram = ReferenceAnalysis.create(
                userId, UUID.randomUUID(), "https://www.instagram.com/reel/eligible", "INSTAGRAM", "eligible",
                "instagram", null, "eligible-page-platform", Set.of());
        entityManager.persist(categorized);
        entityManager.persist(instagram);
        entityManager.flush();

        List<CommonReferenceAnalysis> matching = new ArrayList<>();
        for (int index = 0; index < 4; index++) {
            CommonReferenceAnalysis common = CommonReferenceAnalysis.createReferenceIdeation(
                    userId, List.of(categorized.getSourceId(), instagram.getSourceId()), "eligible-" + index);
            if (index == 2) {
                common.replaceCategories(Set.of());
            }
            commonReferenceAnalysisRepository.saveAndFlush(common);
            commonReferenceAnalysisLineageRepository.saveAllAndFlush(index == 3
                    ? List.of(CommonReferenceAnalysisLineage.of(common.getCommonAnalysisId(), 0,
                            categorized.getSourceId(), HistoryItemType.REFERENCE, instagram.getReferenceAnalysisId()))
                    : List.of(
                            CommonReferenceAnalysisLineage.of(common.getCommonAnalysisId(), 0,
                                    categorized.getSourceId(), HistoryItemType.REFERENCE, categorized.getReferenceAnalysisId()),
                            CommonReferenceAnalysisLineage.of(common.getCommonAnalysisId(), 1,
                                    instagram.getSourceId(), HistoryItemType.REFERENCE, instagram.getReferenceAnalysisId())));
            entityManager.createNativeQuery("""
                    UPDATE common_reference_analyses SET created_at = :createdAt WHERE common_analysis_id = :commonId
                    """).setParameter("createdAt", LocalDateTime.of(2026, 7, 20 + index, 9, 0))
                    .setParameter("commonId", common.getCommonAnalysisId()).executeUpdate();
            if (index < 2) {
                matching.add(common);
            }
        }
        // A hidden reference is still a valid common lineage leaf under the existing contract.
        entityManager.createNativeQuery("""
                UPDATE reference_analyses SET history_visibility = 'HIDDEN' WHERE reference_analysis_id = :referenceId
                """).setParameter("referenceId", instagram.getReferenceAnalysisId()).executeUpdate();
        entityManager.clear();

        for (int pageIndex = 0; pageIndex < 3; pageIndex++) {
            Slice<CombinedHistoryRowProjection> page = findCombinedHistory(
                    userId, "INSTAGRAM", "NEWEST", category.getCategoryId(), "COMMON", false,
                    LocalDateTime.of(2026, 8, 1, 0, 0), PageRequest.of(pageIndex, 1));
            assertThat(page.hasNext()).isEqualTo(pageIndex == 0);
            if (pageIndex == 2) {
                assertThat(page.getContent()).isEmpty();
            } else {
                UUID expectedCommonId = matching.get(1 - pageIndex).getCommonAnalysisId();
                assertThat(page.getContent()).singleElement().satisfies(row -> {
                    assertThat(row.getItemId()).isEqualTo(expectedCommonId);
                    assertThat(row.getCommonSourceIds()).containsExactly(categorized.getSourceId(), instagram.getSourceId());
                    assertThat(row.getCommonReferenceAnalysisIds()).containsExactly(
                            categorized.getReferenceAnalysisId(), instagram.getReferenceAnalysisId());
                    assertThat(row.getCommonCategoryIds()).containsExactly(category.getCategoryId());
                    assertThat(row.getCommonPlatforms()).containsExactly("INSTAGRAM", "YOUTUBE");
                });
            }
        }
    }

    @Test
    void combinedHistory_commonExplicitEmptyCategoriesOverrideDerivedCategories() {
        UUID userId = persistUser();
        ReferenceCategory category = persistCategory(userId, "common-customized");
        UUID firstSourceId = UUID.randomUUID();
        UUID secondSourceId = UUID.randomUUID();
        ReferenceAnalysis first = ReferenceAnalysis.create(
                userId, firstSourceId, "https://youtu.be/custom-first", "YOUTUBE", "custom-first",
                "first", null, "custom-first", Set.of(category));
        ReferenceAnalysis second = ReferenceAnalysis.create(
                userId, secondSourceId, "https://youtu.be/custom-second", "YOUTUBE", "custom-second",
                "second", null, "custom-second", Set.of());
        entityManager.persist(first);
        entityManager.persist(second);
        entityManager.flush();
        CommonReferenceAnalysis common = CommonReferenceAnalysis.create(
                userId, List.of(firstSourceId, secondSourceId), "common", "custom-common");
        common.updateMemo("common memo");
        commonReferenceAnalysisRepository.saveAndFlush(common);
        commonReferenceAnalysisLineageRepository.saveAllAndFlush(List.of(
                CommonReferenceAnalysisLineage.of(common.getCommonAnalysisId(), 0, firstSourceId,
                        HistoryItemType.REFERENCE, first.getReferenceAnalysisId()),
                CommonReferenceAnalysisLineage.of(common.getCommonAnalysisId(), 1, secondSourceId,
                        HistoryItemType.REFERENCE, second.getReferenceAnalysisId())));
        entityManager.clear();

        Slice<CombinedHistoryRowProjection> derived = findCombinedHistory(
                userId, null, "NEWEST", category.getCategoryId(), "COMMON", false,
                LocalDateTime.of(2026, 9, 22, 0, 0), PageRequest.of(0, 20));
        assertThat(derived.hasNext()).isFalse();
        assertThat(derived.getContent()).hasSize(1);

        CommonReferenceAnalysis loaded = commonReferenceAnalysisRepository
                .findByCommonAnalysisIdAndUserIdForUpdate(common.getCommonAnalysisId(), userId).orElseThrow();
        loaded.replaceCategories(Set.of());
        commonReferenceAnalysisRepository.saveAndFlush(loaded);
        entityManager.clear();

        Slice<CombinedHistoryRowProjection> overridden = findCombinedHistory(
                userId, null, "NEWEST", null, "COMMON", false,
                LocalDateTime.of(2026, 9, 22, 0, 0), PageRequest.of(0, 20));
        assertThat(overridden.hasNext()).isFalse();
        assertThat(overridden.getContent()).singleElement().satisfies(row -> {
            assertThat(row.getCommonCategoryIds()).isEmpty();
            assertThat(row.getCommonMemo()).isEqualTo("common memo");
        });
        Slice<CombinedHistoryRowProjection> noLongerMatching = findCombinedHistory(
                userId, null, "NEWEST", category.getCategoryId(), "COMMON", false,
                LocalDateTime.of(2026, 9, 22, 0, 0), PageRequest.of(0, 20));
        assertThat(noLongerMatching.getContent()).isEmpty();
    }

    @Test
    void combinedHistory_commonUsesPersistedLineageOrderAndAggregatedPlatform() {
        UUID userId = persistUser();
        UUID firstSourceId = UUID.randomUUID();
        UUID secondSourceId = UUID.randomUUID();
        ReferenceAnalysis first = ReferenceAnalysis.create(
                userId, firstSourceId, "https://youtu.be/first", "YOUTUBE", "first", "first", null, "common-first", Set.of());
        ReferenceAnalysis second = ReferenceAnalysis.create(
                userId, secondSourceId, "https://www.instagram.com/reel/second", "INSTAGRAM", "second", "second", null, "common-second", Set.of());
        entityManager.persist(first);
        entityManager.persist(second);
        entityManager.flush();
        CommonReferenceAnalysis common = CommonReferenceAnalysis.create(
                userId, List.of(secondSourceId, firstSourceId), "common", "common-key");
        commonReferenceAnalysisRepository.saveAndFlush(common);
        commonReferenceAnalysisLineageRepository.saveAllAndFlush(List.of(
                CommonReferenceAnalysisLineage.of(common.getCommonAnalysisId(), 0, secondSourceId, HistoryItemType.REFERENCE, second.getReferenceAnalysisId()),
                CommonReferenceAnalysisLineage.of(common.getCommonAnalysisId(), 1, firstSourceId, HistoryItemType.REFERENCE, first.getReferenceAnalysisId())));

        Slice<CombinedHistoryRowProjection> page = findCombinedHistory(
                userId, "INSTAGRAM", "NEWEST", null, false,
                LocalDateTime.of(2026, 8, 1, 0, 0), PageRequest.of(0, 20));

        CombinedHistoryRowProjection row = page.getContent().stream()
                .filter(item -> "COMMON".equals(item.getItemType())).findFirst().orElseThrow();
        assertThat(row.getCommonSourceIds()).containsExactly(secondSourceId, firstSourceId);
        assertThat(row.getCommonPlatforms()).containsExactly("INSTAGRAM", "YOUTUBE");
    }

    @Test
    void combinedHistory_includesIdeationCommonRowsWithExactLineageOwnership() {
        UUID userId = persistUser();
        ReferenceCategory category = persistCategory(userId, "ideation-filter");
        UUID firstSourceId = UUID.randomUUID();
        UUID secondSourceId = UUID.randomUUID();
        ReferenceAnalysis first = ReferenceAnalysis.create(userId, firstSourceId, "https://youtu.be/ideation-first",
                "YOUTUBE", "ideation-first", "first", null, "ideation-first", Set.of(category));
        ReferenceAnalysis second = ReferenceAnalysis.create(userId, secondSourceId, "https://youtu.be/ideation-second",
                "YOUTUBE", "ideation-second", "second", null, "ideation-second", Set.of());
        entityManager.persist(first);
        entityManager.persist(second);
        entityManager.flush();

        CommonReferenceAnalysis ideation = CommonReferenceAnalysis.createReferenceIdeation(
                userId, List.of(firstSourceId, secondSourceId), "ideation-history");
        ideation.complete(java.util.Map.of("schemaVersion", "reference-ideation.v1"));
        commonReferenceAnalysisRepository.saveAndFlush(ideation);
        commonReferenceAnalysisLineageRepository.saveAllAndFlush(List.of(
                CommonReferenceAnalysisLineage.of(ideation.getCommonAnalysisId(), 0, firstSourceId,
                        HistoryItemType.REFERENCE, first.getReferenceAnalysisId()),
                CommonReferenceAnalysisLineage.of(ideation.getCommonAnalysisId(), 1, secondSourceId,
                        HistoryItemType.REFERENCE, second.getReferenceAnalysisId())));

        UUID foreignUserId = persistUser();
        ReferenceAnalysis foreignReference = ReferenceAnalysis.create(foreignUserId, UUID.randomUUID(),
                "https://youtu.be/foreign-ideation", "YOUTUBE", "foreign", "foreign", null,
                "foreign-ideation", Set.of());
        entityManager.persist(foreignReference);
        entityManager.flush();
        CommonReferenceAnalysis foreignIdeation = CommonReferenceAnalysis.createReferenceIdeation(
                foreignUserId, List.of(foreignReference.getSourceId()), "foreign-history");
        foreignIdeation.complete(java.util.Map.of("schemaVersion", "reference-ideation.v1"));
        commonReferenceAnalysisRepository.saveAndFlush(foreignIdeation);
        commonReferenceAnalysisLineageRepository.saveAndFlush(CommonReferenceAnalysisLineage.of(
                foreignIdeation.getCommonAnalysisId(), 0, foreignReference.getSourceId(), HistoryItemType.REFERENCE,
                foreignReference.getReferenceAnalysisId()));
        // These candidates have no eligible leaf: wrong selected ID, foreign owner, or malformed completed payload.
        ReferenceAnalysis malformed = completed(userId, "malformed-common-leaf", ReferenceAnalysisV2Fixture.result());
        entityManager.persist(malformed);
        entityManager.flush();
        List<CommonReferenceAnalysis> invalid = new ArrayList<>();
        for (ReferenceAnalysis leaf : List.of(first, foreignReference, malformed)) {
            CommonReferenceAnalysis common = CommonReferenceAnalysis.createReferenceIdeation(
                    userId, List.of(leaf.getSourceId()), "invalid-common-" + invalid.size());
            commonReferenceAnalysisRepository.saveAndFlush(common);
            commonReferenceAnalysisLineageRepository.saveAndFlush(CommonReferenceAnalysisLineage.of(
                    common.getCommonAnalysisId(), 0, leaf.getSourceId(), HistoryItemType.REFERENCE,
                    leaf == first ? UUID.randomUUID() : leaf.getReferenceAnalysisId()));
            invalid.add(common);
        }
        entityManager.clear();

        Slice<CombinedHistoryRowProjection> page = findCombinedHistory(
                userId, "YOUTUBE", "NEWEST", null, false,
                LocalDateTime.of(2026, 8, 1, 0, 0), PageRequest.of(0, 20));

        assertThat(page.getContent()).hasSize(3);
        Slice<CombinedHistoryRowProjection> basic = findCombinedHistory(
                userId, null, "NEWEST", null, false,
                LocalDateTime.of(2026, 8, 1, 0, 0), PageRequest.of(0, 20));
        assertThat(basic.getContent()).extracting(CombinedHistoryRowProjection::getItemId)
                .containsExactlyElementsOf(page.getContent().stream().map(CombinedHistoryRowProjection::getItemId).toList())
                .doesNotContainAnyElementsOf(invalid.stream().map(CommonReferenceAnalysis::getCommonAnalysisId).toList());
        assertThat(page.hasNext()).isFalse();
        CombinedHistoryRowProjection ideationRow = page.getContent().stream()
                .filter(row -> "COMMON".equals(row.getItemType()))
                .findFirst().orElseThrow();
        assertThat(ideationRow.getItemId()).isEqualTo(ideation.getCommonAnalysisId());
        assertThat(ideationRow.getCommonContractVersion())
                .isEqualTo(CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1);
        assertThat(ideationRow.getCommonReferenceAnalysisIds())
                .containsExactly(first.getReferenceAnalysisId(), second.getReferenceAnalysisId());
        assertThat(page.getContent()).extracting(CombinedHistoryRowProjection::getItemId)
                .doesNotContain(foreignIdeation.getCommonAnalysisId());

        Slice<CombinedHistoryRowProjection> categoryPage = findCombinedHistory(
                userId, "YOUTUBE", "NEWEST", category.getCategoryId(), false,
                LocalDateTime.of(2026, 8, 1, 0, 0), PageRequest.of(0, 20));
        assertThat(categoryPage.hasNext()).isFalse();
        assertThat(categoryPage.getContent()).hasSize(2);
        assertThat(categoryPage.getContent()).extracting(CombinedHistoryRowProjection::getItemType)
                .contains("COMMON", "REFERENCE");
    }

    @Test
    void combinedHistory_rawPresentationRetainsInvalidExtraLeafAndParallelNullPositions() {
        UUID userId = persistUser();
        ReferenceAnalysis first = completed(userId, "raw-first", ReferenceAnalysisV3Fixture.result());
        ReferenceAnalysis invalid = completed(userId, "raw-invalid", ReferenceAnalysisV2Fixture.result());
        ReferenceAnalysis last = completed(userId, "raw-last", ReferenceAnalysisV3Fixture.result());
        for (ReferenceAnalysis leaf : List.of(first, invalid, last)) entityManager.persist(leaf);
        entityManager.flush();
        CommonReferenceAnalysis common = CommonReferenceAnalysis.create(
                userId, List.of(last.getSourceId(), invalid.getSourceId(), first.getSourceId()),
                "raw", "raw-presentation");
        commonReferenceAnalysisRepository.saveAndFlush(common);
        commonReferenceAnalysisLineageRepository.saveAllAndFlush(List.of(
                CommonReferenceAnalysisLineage.of(common.getCommonAnalysisId(), 2, first.getSourceId(),
                        HistoryItemType.REFERENCE, first.getReferenceAnalysisId()),
                CommonReferenceAnalysisLineage.of(common.getCommonAnalysisId(), 0, last.getSourceId(),
                        HistoryItemType.REFERENCE, last.getReferenceAnalysisId()),
                CommonReferenceAnalysisLineage.of(common.getCommonAnalysisId(), 1, invalid.getSourceId(),
                        HistoryItemType.REFERENCE, invalid.getReferenceAnalysisId())));
        // Legacy nullable metadata retains its position in every parallel array.
        entityManager.createNativeQuery("ALTER TABLE reference_analyses ALTER COLUMN platform_video_id DROP NOT NULL")
                .executeUpdate();
        entityManager.createNativeQuery("ALTER TABLE reference_analyses ALTER COLUMN source_url DROP NOT NULL")
                .executeUpdate();
        entityManager.createNativeQuery("""
                UPDATE reference_analyses SET platform_video_id = NULL, source_url = NULL
                WHERE reference_analysis_id = :id
                """).setParameter("id", invalid.getReferenceAnalysisId()).executeUpdate();
        entityManager.clear();
        Slice<CombinedHistoryRowProjection> page = findCombinedHistory(
                userId, null, "NEWEST", null, "COMMON", false,
                LocalDateTime.of(2026, 8, 1, 0, 0), PageRequest.of(0, 1));
        assertThat(page.getContent()).singleElement().satisfies(row -> {
            assertThat(row.getCommonSourceIds()).containsExactly(last.getSourceId(), first.getSourceId());
            assertThat(row.getCommonPresentationOrdinals()).containsExactly(0, 1, 2);
            assertThat(row.getCommonPresentationSourceIds()).containsExactly(
                    last.getSourceId(), invalid.getSourceId(), first.getSourceId());
            assertThat(row.getCommonPresentationReferenceAnalysisIds()).containsExactly(
                    last.getReferenceAnalysisId(), invalid.getReferenceAnalysisId(), first.getReferenceAnalysisId());
            assertThat(row.getCommonPresentationPlatforms()).containsExactly("YOUTUBE", "YOUTUBE", "YOUTUBE");
            assertThat(row.getCommonPresentationPlatformVideoIds()).containsExactly("raw-last", null, "raw-first");
            assertThat(row.getCommonPresentationSourceUrls()).containsExactly(
                    "https://youtu.be/raw-last", null, "https://youtu.be/raw-first");
            assertThat(row.getCommonThumbnailStorageKeys()).isNull();
        });
        assertThat(page.hasNext()).isFalse();
    }

    @Test
    void combinedHistory_rawPresentationEnforcesOwnerAndIdeationSelectedReferenceJoin() {
        UUID userId = persistUser();
        ReferenceAnalysis valid = completed(userId, "raw-owned", ReferenceAnalysisV3Fixture.result());
        ReferenceAnalysis wrongSelected = completed(userId, "raw-wrong-selected", ReferenceAnalysisV3Fixture.result());
        ReferenceAnalysis selectedProject = completed(userId, "raw-project-selected", ReferenceAnalysisV3Fixture.result());
        ReferenceAnalysis foreign = completed(persistUser(), "raw-foreign", ReferenceAnalysisV3Fixture.result());
        for (ReferenceAnalysis leaf : List.of(valid, wrongSelected, selectedProject, foreign)) entityManager.persist(leaf);
        entityManager.flush();
        CommonReferenceAnalysis common = CommonReferenceAnalysis.createReferenceIdeation(
                userId, List.of(foreign.getSourceId(), wrongSelected.getSourceId(),
                        selectedProject.getSourceId(), valid.getSourceId()), "raw-ownership");
        commonReferenceAnalysisRepository.saveAndFlush(common);
        commonReferenceAnalysisLineageRepository.saveAllAndFlush(List.of(
                CommonReferenceAnalysisLineage.of(common.getCommonAnalysisId(), 0, foreign.getSourceId(),
                        HistoryItemType.REFERENCE, foreign.getReferenceAnalysisId()),
                CommonReferenceAnalysisLineage.of(common.getCommonAnalysisId(), 1, wrongSelected.getSourceId(),
                        HistoryItemType.REFERENCE, valid.getReferenceAnalysisId()),
                CommonReferenceAnalysisLineage.of(common.getCommonAnalysisId(), 2, selectedProject.getSourceId(),
                        HistoryItemType.PROJECT, selectedProject.getReferenceAnalysisId()),
                CommonReferenceAnalysisLineage.of(common.getCommonAnalysisId(), 3, valid.getSourceId(),
                        HistoryItemType.REFERENCE, valid.getReferenceAnalysisId())));
        entityManager.clear();
        Slice<CombinedHistoryRowProjection> page = findCombinedHistory(
                userId, null, "NEWEST", null, "COMMON", false,
                LocalDateTime.of(2026, 8, 1, 0, 0), PageRequest.of(0, 20));
        assertThat(page.getContent()).singleElement().satisfies(row -> {
            assertThat(row.getCommonSourceIds()).containsExactly(valid.getSourceId());
            assertThat(row.getCommonPresentationOrdinals()).containsExactly(3);
            assertThat(row.getCommonPresentationSourceIds()).containsExactly(valid.getSourceId());
            assertThat(row.getCommonPresentationReferenceAnalysisIds()).containsExactly(valid.getReferenceAnalysisId());
        });
    }

    @Test
    void sourceMetadataProjectionIsAvailableInFastHydrationAndFilteredFallback() throws Exception {
        UUID owner = persistUser();
        var withSnapshot = completed(owner, "snapshot-projection", ReferenceAnalysisV3Fixture.result());
        withSnapshot.attachSourceMetadata(java.util.Map.of("schemaVersion", "reference-source-metadata.v1",
                "collectedAt", "2026-10-28T01:00:00Z", "viewCount", 0, "caption", "source caption"));
        var old = completed(owner, "snapshot-absent", ReferenceAnalysisV3Fixture.result());
        entityManager.persist(withSnapshot);
        entityManager.persist(old);
        entityManager.flush();
        entityManager.clear();
        for (String platform : new String[]{null, "YOUTUBE"}) {
            var rows = platform == null
                    ? projectRepository.hydrateReferenceHistory(owner, List.of(withSnapshot.getReferenceAnalysisId(), old.getReferenceAnalysisId()), false)
                    : findCombinedHistory(owner, platform, "NEWEST", false,
                            LocalDateTime.of(2026, 10, 28, 0, 0), PageRequest.of(0, 20)).getContent();
            assertThat(rows).hasSize(2);
            var snapshotRow = rows.stream().filter(row -> withSnapshot.getReferenceAnalysisId().equals(row.getReferenceAnalysisId())).findFirst().orElseThrow();
            var summary = com.java.bukae.project.dto.response.ReferenceSourceMetadataSummary.fromJson(snapshotRow.getReferenceSourceMetadata());
            assertThat(summary.viewCount()).isZero();
            assertThat(rows.stream().filter(row -> old.getReferenceAnalysisId().equals(row.getReferenceAnalysisId())).findFirst().orElseThrow()
                    .getReferenceSourceMetadata()).isNull();
        }
    }

    @Test
    void historyThumbnailBatchProjectionMapsNativeCommonAnalysisIdAlias() {
        UUID userId = persistUser();
        UUID commonId;
        UUID firstSourceId = UUID.randomUUID();
        UUID secondSourceId = UUID.randomUUID();
        ReferenceAnalysis first = ReferenceAnalysis.create(
                userId, firstSourceId, "https://youtu.be/projection-first", "YOUTUBE", "projection-first",
                "first", null, "projection-first", Set.of());
        ReferenceAnalysis second = ReferenceAnalysis.create(
                userId, secondSourceId, "https://www.tiktok.com/@bukae/video/projection-second", "TIKTOK",
                "projection-second", "second", null, "projection-second", Set.of());
        entityManager.persist(first);
        entityManager.persist(second);
        entityManager.flush();
        CommonReferenceAnalysis common = CommonReferenceAnalysis.create(
                userId, List.of(secondSourceId, firstSourceId), "projection", "projection-key");
        commonReferenceAnalysisRepository.saveAndFlush(common);
        commonId = common.getCommonAnalysisId();
        commonReferenceAnalysisLineageRepository.saveAllAndFlush(List.of(
                CommonReferenceAnalysisLineage.of(commonId, 0, secondSourceId, HistoryItemType.REFERENCE,
                        second.getReferenceAnalysisId()),
                CommonReferenceAnalysisLineage.of(commonId, 1, firstSourceId, HistoryItemType.REFERENCE,
                        first.getReferenceAnalysisId())));
        entityManager.clear();

        List<CommonReferenceThumbnailRowProjection> rows = commonReferenceAnalysisRepository.findOrderedRowsForHistory(
                userId, List.of(commonId));

        assertThat(rows).hasSize(2);
        assertThat(rows).extracting(CommonReferenceThumbnailRowProjection::getCommonAnalysisId)
                .containsOnly(commonId);
        assertThat(rows).extracting(CommonReferenceThumbnailRowProjection::getOrdinal).containsExactly(0, 1);
        assertThat(rows).extracting(CommonReferenceThumbnailRowProjection::getLeafSourceId)
                .containsExactly(secondSourceId, firstSourceId);
        assertThat(rows).extracting(CommonReferenceThumbnailRowProjection::getReferenceAnalysisId)
                .containsExactly(second.getReferenceAnalysisId(), first.getReferenceAnalysisId());
    }

    private CombinedHistoryRowProjection findReference(
            Slice<CombinedHistoryRowProjection> firstPage,
            Slice<CombinedHistoryRowProjection> secondPage,
            UUID referenceAnalysisId
    ) {
        return java.util.stream.Stream.concat(firstPage.getContent().stream(), secondPage.getContent().stream())
                .filter(row -> referenceAnalysisId.equals(row.getReferenceAnalysisId()))
                .findFirst()
                .orElseThrow();
    }

    private UUID persistUser() {
        String unique = UUID.randomUUID().toString();
        return userRepository.saveAndFlush(User.builder()
                .email("combined-history-" + unique + "@example.com")
                .name("combined-history")
                .provider("test")
                .providerId("combined-history-" + unique)
                .build()).getId();
    }

    private ReferenceCategory persistCategory(UUID userId, String suffix) {
        String name = "category-" + suffix + "-" + UUID.randomUUID().toString().substring(0, 8);
        ReferenceCategory category = ReferenceCategory.create(
                userId,
                name,
                name);
        return referenceCategoryRepository.saveAndFlush(category);
    }
    // Existing tests deliberately exercise fallback within their uncommitted write fixture transaction.
    private Slice<CombinedHistoryRowProjection> findCombinedHistory(UUID userId, String platform, String sort,
            boolean enforcement, LocalDateTime now, org.springframework.data.domain.Pageable pageable) {
        return findCombinedHistory(userId, platform, sort, null, null, enforcement, now, pageable);
    }
    private Slice<CombinedHistoryRowProjection> findCombinedHistory(UUID userId, String platform, String sort,
            UUID category, boolean enforcement, LocalDateTime now, org.springframework.data.domain.Pageable pageable) {
        return findCombinedHistory(userId, platform, sort, category, null, enforcement, now, pageable);
    }
    private Slice<CombinedHistoryRowProjection> findCombinedHistory(UUID userId, String platform, String sort,
            UUID category, String itemType, boolean enforcement, LocalDateTime now, org.springframework.data.domain.Pageable pageable) {
        return projectRepository.findCombinedHistoryFallback(userId, platform, sort, category, itemType, enforcement, now, pageable);
    }

}
