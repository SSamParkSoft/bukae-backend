package com.java.bukae.project.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.project.dto.request.SelectCategoryRequest;
import com.java.bukae.project.dto.request.SubmitIntakeRequest;
import com.java.bukae.project.dto.response.CategorySelectionResponse;
import com.java.bukae.project.dto.response.IntakeResponse;
import com.java.bukae.project.entity.ContentCategory;
import com.java.bukae.project.entity.BenchmarkAnalysis;
import com.java.bukae.project.entity.ProductFactSheet;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectCurrentStep;
import com.java.bukae.project.entity.ProjectStatus;
import com.java.bukae.project.entity.ProjectView;
import com.java.bukae.project.repository.BenchmarkAnalysisRepository;
import com.java.bukae.project.repository.IntakeSubmissionRepository;
import com.java.bukae.project.repository.ProductFactSheetRepository;
import com.java.bukae.project.repository.ProjectEventRepository;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ProjectViewRepository;
import com.java.bukae.project.workflow.TemporalWorkflowGateway;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSelectCategorySignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitIntakeSignal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ProjectIntakeServiceTest {

    @Mock
    private ProjectRepository projectRepository;
    @Mock
    private ProjectViewRepository projectViewRepository;
    @Mock
    private ProjectEventRepository projectEventRepository;
    @Mock
    private BenchmarkAnalysisRepository benchmarkAnalysisRepository;
    @Mock
    private IntakeSubmissionRepository intakeSubmissionRepository;
    @Mock
    private ProductFactSheetRepository productFactSheetRepository;

    @Mock
    private TemporalWorkflowGateway temporalWorkflowGateway;

    @InjectMocks
    private ProjectIntakeService projectIntakeService;

    @Test
    @DisplayName("카테고리 선택은 분석 완료 이후 intake 폼 단계로 전이되어야 한다")
    void selectCategory_shouldAdvanceProjectToIntakeForm() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "테스트");
        project.updateStatus(ProjectStatus.INTAKE_READY, ProjectCurrentStep.CATEGORY_SELECTION);

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(benchmarkAnalysisRepository.findTopByProjectIdAndStatusOrderByCompletedAtDesc(any(), any()))
                .willReturn(Optional.of(org.mockito.Mockito.mock(BenchmarkAnalysis.class)));
        given(projectRepository.save(any(Project.class))).willAnswer(invocation -> {
            Project saved = invocation.getArgument(0);
            setAuditFields(saved);
            return saved;
        });
        given(projectViewRepository.findById(project.getProjectId())).willReturn(Optional.of(ProjectView.from(project)));
        given(projectViewRepository.save(any(ProjectView.class))).willAnswer(invocation -> invocation.getArgument(0));

        CategorySelectionResponse response = projectIntakeService.selectCategory(
                project.getProjectId(),
                userId,
                new SelectCategoryRequest("PRODUCT_PROMOTION")
        );

        ArgumentCaptor<ProjectWorkflowSelectCategorySignal> signalCaptor =
                ArgumentCaptor.forClass(ProjectWorkflowSelectCategorySignal.class);
        verify(temporalWorkflowGateway).selectCategory(signalCaptor.capture());

        assertThat(response.category()).isEqualTo("PRODUCT_PROMOTION");
        assertThat(response.projectStatus()).isEqualTo(ProjectStatus.INTAKE_READY.name());
        assertThat(response.currentStep()).isEqualTo(ProjectCurrentStep.INTAKE_FORM.name());
        assertThat(signalCaptor.getValue().category()).isEqualTo("PRODUCT_PROMOTION");
    }

    @Test
    @DisplayName("legacy alias 카테고리를 선택해도 canonical 이름으로 정규화되어야 한다")
    void selectCategory_shouldNormalizeLegacyAliasToCanonicalName() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "테스트");
        project.updateStatus(ProjectStatus.INTAKE_READY, ProjectCurrentStep.CATEGORY_SELECTION);

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(benchmarkAnalysisRepository.findTopByProjectIdAndStatusOrderByCompletedAtDesc(any(), any()))
                .willReturn(Optional.of(org.mockito.Mockito.mock(BenchmarkAnalysis.class)));
        given(projectRepository.save(any(Project.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(projectViewRepository.findById(project.getProjectId())).willReturn(Optional.of(ProjectView.from(project)));
        given(projectViewRepository.save(any(ProjectView.class))).willAnswer(invocation -> invocation.getArgument(0));

        CategorySelectionResponse response = projectIntakeService.selectCategory(
                project.getProjectId(),
                userId,
                new SelectCategoryRequest("TUTORIAL")
        );

        ArgumentCaptor<ProjectWorkflowSelectCategorySignal> signalCaptor =
                ArgumentCaptor.forClass(ProjectWorkflowSelectCategorySignal.class);
        verify(temporalWorkflowGateway).selectCategory(signalCaptor.capture());

        assertThat(response.category()).isEqualTo("INFORMATION_TUTORIAL");
        assertThat(signalCaptor.getValue().category()).isEqualTo("INFORMATION_TUTORIAL");
        assertThat(project.getCategory()).isEqualTo(ContentCategory.INFORMATION_TUTORIAL);
    }

    @Test
    @DisplayName("intake 제출은 product_fact_sheet를 생성하고 planning 단계로 전이해야 한다")
    void submitIntake_shouldCreateFactSheetAndAdvanceToPlanning() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "테스트");
        project.updateCategory(ContentCategory.PRODUCT_PROMOTION);
        project.updateStatus(ProjectStatus.INTAKE_READY, ProjectCurrentStep.INTAKE_FORM);

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(intakeSubmissionRepository.findTopByProjectIdOrderByVersionNoDesc(project.getProjectId()))
                .willReturn(Optional.empty());
        given(intakeSubmissionRepository.save(any())).willAnswer(invocation -> {
            Object saved = invocation.getArgument(0);
            setAuditFields(saved);
            return saved;
        });
        given(productFactSheetRepository.save(any())).willAnswer(invocation -> {
            Object saved = invocation.getArgument(0);
            setAuditFields(saved);
            return saved;
        });
        given(projectRepository.save(any(Project.class))).willAnswer(invocation -> {
            Project saved = invocation.getArgument(0);
            setAuditFields(saved);
            return saved;
        });
        given(projectViewRepository.findById(project.getProjectId())).willReturn(Optional.of(ProjectView.from(project)));
        given(projectViewRepository.save(any(ProjectView.class))).willAnswer(invocation -> invocation.getArgument(0));

        IntakeResponse response = projectIntakeService.submitIntake(
                project.getProjectId(),
                userId,
                new SubmitIntakeRequest(
                        "PRODUCT_PROMOTION",
                        new SubmitIntakeRequest.IntakePayload(
                                "https://example.com/item/123",
                                "에어슬림 무선 청소기",
                                "가벼운 무선 청소기",
                                "무거운 청소기는 자주 꺼내 쓰기 부담스럽다",
                                List.of("가볍다", "보관이 쉽다"),
                                List.of("초경량 설계"),
                                "출시 할인 15%",
                                "20~30대 1인가구",
                                "상세페이지 클릭 유도",
                                "optional",
                                "voiceover",
                                25,
                                List.of("YOUTUBE", "INSTAGRAM"),
                                true,
                                "집",
                                List.of("가볍게 꺼내 쓴다"),
                                List.of("평생 고장 안 남")
                        )
                )
        );

        ArgumentCaptor<ProjectWorkflowSubmitIntakeSignal> signalCaptor =
                ArgumentCaptor.forClass(ProjectWorkflowSubmitIntakeSignal.class);
        ArgumentCaptor<ProductFactSheet> factSheetCaptor = ArgumentCaptor.forClass(ProductFactSheet.class);
        verify(productFactSheetRepository).save(factSheetCaptor.capture());
        verify(temporalWorkflowGateway).submitIntake(signalCaptor.capture());

        assertThat(response.projectStatus()).isEqualTo(ProjectStatus.PLANNING_READY.name());
        assertThat(response.currentStep()).isEqualTo(ProjectCurrentStep.PLANNING.name());
        assertThat(response.productFactSheet()).containsEntry("product_name", "에어슬림 무선 청소기");
        assertThat(factSheetCaptor.getValue().getFactSheetPayload()).containsEntry("cta_goal", "상세페이지 클릭 유도");
        assertThat(response.productFactSheet()).containsEntry("shoot_environment", "집");
        assertThat(response.normalizedFormPayload()).containsEntry("required_fields_completed", true);
        assertThat(((Map<?, ?>) response.normalizedFormPayload().get("fixed_inputs")).get("shoot_planned")).isEqualTo(true);
        assertThat(((Map<?, ?>) response.normalizedFormPayload().get("input_quality")).get("completeness_score")).isEqualTo(1.0);
        assertThat(signalCaptor.getValue().category()).isEqualTo("PRODUCT_PROMOTION");
    }

    @Test
    @DisplayName("intake 제출은 전략적으로 비어 있는 필드를 normalized payload에 missing_fields로 남겨야 한다")
    void submitIntake_shouldRecordStrategicMissingFields() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "테스트");
        project.updateCategory(ContentCategory.PRODUCT_PROMOTION);
        project.updateStatus(ProjectStatus.INTAKE_READY, ProjectCurrentStep.INTAKE_FORM);

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(intakeSubmissionRepository.findTopByProjectIdOrderByVersionNoDesc(project.getProjectId()))
                .willReturn(Optional.empty());
        given(intakeSubmissionRepository.save(any())).willAnswer(invocation -> invocation.getArgument(0));
        given(productFactSheetRepository.save(any())).willAnswer(invocation -> invocation.getArgument(0));
        given(projectRepository.save(any(Project.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(projectViewRepository.findById(project.getProjectId())).willReturn(Optional.of(ProjectView.from(project)));
        given(projectViewRepository.save(any(ProjectView.class))).willAnswer(invocation -> invocation.getArgument(0));

        IntakeResponse response = projectIntakeService.submitIntake(
                project.getProjectId(),
                userId,
                new SubmitIntakeRequest(
                        "PRODUCT_PROMOTION",
                        new SubmitIntakeRequest.IntakePayload(
                                null,
                                "에어슬림 무선 청소기",
                                null,
                                "무거운 청소기는 자주 꺼내 쓰기 부담스럽다",
                                List.of("가볍다"),
                                List.of(),
                                null,
                                "20~30대 1인가구",
                                "상세페이지 클릭 유도",
                                null,
                                null,
                                null,
                                List.of(),
                                true,
                                null,
                                List.of(),
                                List.of()
                        )
                )
        );

        assertThat(response.normalizedFormPayload()).containsEntry("required_fields_completed", false);
        assertThat((List<String>) response.normalizedFormPayload().get("missing_fields"))
                .contains("face_exposure_plan", "target_duration_sec", "upload_platforms", "shoot_environment")
                .doesNotContain("shoot_planned");
        assertThat(((Map<?, ?>) response.productFactSheet().get("input_quality")).get("has_target_duration")).isEqualTo(false);
        assertThat((List<String>) response.productFactSheet().get("strategic_gaps"))
                .contains("face_exposure_plan", "target_duration_sec", "upload_platforms", "shoot_environment");
    }

    @Test
    @DisplayName("intake 제출은 카테고리가 없으면 실패해야 한다")
    void submitIntake_shouldFailWhenCategoryMissing() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "테스트");

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));

        assertThatThrownBy(() -> projectIntakeService.submitIntake(
                project.getProjectId(),
                userId,
                new SubmitIntakeRequest(
                        "PRODUCT_PROMOTION",
                        new SubmitIntakeRequest.IntakePayload(
                                null,
                                "상품명",
                                null,
                                "문제",
                                List.of("장점"),
                                List.of(),
                                null,
                                "타겟",
                                "CTA",
                                null,
                                null,
                                15,
                                List.of("YOUTUBE"),
                                false,
                                null,
                                List.of(),
                                List.of()
                        )
                )
        )).isInstanceOf(BusinessException.class)
                .hasMessage("카테고리를 먼저 선택해야 합니다.");
    }

    private void setAuditFields(Object entity) {
        org.springframework.test.util.ReflectionTestUtils.setField(entity, "createdAt", LocalDateTime.now());
        org.springframework.test.util.ReflectionTestUtils.setField(entity, "updatedAt", LocalDateTime.now());
    }
}
