package com.java.bukae.project.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.project.dto.request.HistoryMutationRequest;
import com.java.bukae.project.entity.CommonReferenceAnalysis;
import com.java.bukae.project.entity.HistoryMutationOperation;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.entity.ReferenceCategory;
import com.java.bukae.project.repository.CommonReferenceAnalysisRepository;
import com.java.bukae.project.repository.HistoryMutationOperationRepository;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ReferenceAnalysisRepository;
import com.java.bukae.project.repository.ReferenceCategoryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class HistoryMutationServiceTest {

    @Mock private ProjectRepository projectRepository;
    @Mock private ReferenceAnalysisRepository referenceAnalysisRepository;
    @Mock private CommonReferenceAnalysisRepository commonReferenceAnalysisRepository;
    @Mock private ReferenceCategoryRepository referenceCategoryRepository;
    @Mock private HistoryMutationOperationRepository operationRepository;

    private HistoryMutationService service;

    @BeforeEach
    void setUp() {
        given(operationRepository.save(any())).willAnswer(invocation -> invocation.getArgument(0));
        service = new HistoryMutationService(projectRepository, referenceAnalysisRepository,
                commonReferenceAnalysisRepository, referenceCategoryRepository, operationRepository,
                new ObjectMapper().findAndRegisterModules());
    }

    @Test
    void mutateSingle_updatesMemoAndCategoriesForAllItemTypes() {
        UUID userId = UUID.randomUUID();
        ReferenceCategory category = ReferenceCategory.create(userId, "업무", "업무");
        ReflectionTestUtils.setField(category, "categoryId", UUID.randomUUID());
        given(referenceCategoryRepository.findByCategoryIdAndUserId(category.getCategoryId(), userId))
                .willReturn(Optional.of(category));
        given(operationRepository.findForUpdate(any(), any())).willReturn(Optional.empty());

        Project project = Project.create(userId, "project");
        given(projectRepository.findByProjectIdAndUserIdForUpdate(project.getProjectId(), userId))
                .willReturn(Optional.of(project));
        service.mutateSingle(userId, "PROJECT", project.getProjectId().toString(),
                new HistoryMutationRequest(null, null, " project memo ", List.of(category.getCategoryId())),
                "project-metadata");
        assertThat(project.getMemo()).isEqualTo("project memo");
        assertThat(project.getReferenceCategories()).containsExactly(category);

        ReferenceAnalysis reference = ReferenceAnalysis.create(
                userId, UUID.randomUUID(), "https://youtu.be/reference", "YOUTUBE", "reference",
                "reference", "old", "reference-key", Set.of(category));
        ReflectionTestUtils.setField(reference, "referenceAnalysisId", UUID.randomUUID());
        given(referenceAnalysisRepository.findByReferenceAnalysisIdAndUserIdForUpdate(
                reference.getReferenceAnalysisId(), userId)).willReturn(Optional.of(reference));
        service.mutateSingle(userId, "REFERENCE", reference.getReferenceAnalysisId().toString(),
                new HistoryMutationRequest(null, null, "   ", List.of()), "reference-metadata");
        assertThat(reference.getMemo()).isNull();
        assertThat(reference.getCategories()).isEmpty();

        CommonReferenceAnalysis common = CommonReferenceAnalysis.create(
                userId, List.of(UUID.randomUUID(), UUID.randomUUID()), "common", "common-key");
        ReflectionTestUtils.setField(common, "commonAnalysisId", UUID.randomUUID());
        given(commonReferenceAnalysisRepository.findByCommonAnalysisIdAndUserIdForUpdate(
                common.getCommonAnalysisId(), userId)).willReturn(Optional.of(common));
        service.mutateSingle(userId, "COMMON", common.getCommonAnalysisId().toString(),
                new HistoryMutationRequest(null, null, "common memo", List.of()), "common-metadata");
        assertThat(common.getMemo()).isEqualTo("common memo");
        assertThat(common.isCategoriesCustomized()).isTrue();
        assertThat(common.getCategories()).isEmpty();
    }

    @Test
    void mutateSingle_replaysRecordedResponseWithoutResolvingDeletedCategory() {
        UUID userId = UUID.randomUUID();
        ReferenceCategory category = ReferenceCategory.create(userId, "삭제 예정", "삭제 예정");
        ReflectionTestUtils.setField(category, "categoryId", UUID.randomUUID());
        ReferenceAnalysis reference = ReferenceAnalysis.create(
                userId, UUID.randomUUID(), "https://youtu.be/replay", "YOUTUBE", "replay",
                "reference", null, "replay-reference", Set.of());
        ReflectionTestUtils.setField(reference, "referenceAnalysisId", UUID.randomUUID());
        given(referenceCategoryRepository.findByCategoryIdAndUserId(category.getCategoryId(), userId))
                .willReturn(Optional.of(category));
        given(referenceAnalysisRepository.findByReferenceAnalysisIdAndUserIdForUpdate(
                reference.getReferenceAnalysisId(), userId)).willReturn(Optional.of(reference));

        AtomicReference<HistoryMutationOperation> recorded = new AtomicReference<>();
        given(operationRepository.findForUpdate(userId, "replay-key"))
                .willAnswer(invocation -> Optional.ofNullable(recorded.get()));
        given(operationRepository.save(any())).willAnswer(invocation -> {
            HistoryMutationOperation operation = invocation.getArgument(0);
            recorded.set(operation);
            return operation;
        });
        HistoryMutationRequest request = new HistoryMutationRequest(
                null, null, "memo", List.of(category.getCategoryId()));

        var first = service.mutateSingle(userId, "REFERENCE", reference.getReferenceAnalysisId().toString(),
                request, "replay-key");
        var replay = service.mutateSingle(userId, "REFERENCE", reference.getReferenceAnalysisId().toString(),
                request, "replay-key");

        assertThat(replay).isEqualTo(first);
        verify(referenceCategoryRepository, times(1))
                .findByCategoryIdAndUserId(category.getCategoryId(), userId);
        verify(referenceAnalysisRepository, times(1))
                .findByReferenceAnalysisIdAndUserIdForUpdate(reference.getReferenceAnalysisId(), userId);
    }
}
