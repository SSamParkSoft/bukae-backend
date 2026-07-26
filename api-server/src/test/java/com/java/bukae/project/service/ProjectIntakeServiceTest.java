package com.java.bukae.project.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.observability.service.ProductEventRecorder;
import com.java.bukae.project.dto.request.SubmitIntakeRequest;
import com.java.bukae.project.dto.response.IntakeResponse;
import com.java.bukae.project.entity.ContentCategory;
import com.java.bukae.project.entity.IntakeSubmission;
import com.java.bukae.project.entity.ProductFactSheet;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectCurrentStep;
import com.java.bukae.project.entity.ProjectStatus;
import com.java.bukae.project.entity.ProjectView;
import com.java.bukae.project.entity.ReferenceUsageMode;
import com.java.bukae.project.entity.SelectedCreationMode;
import com.java.bukae.project.repository.BenchmarkAnalysisRepository;
import com.java.bukae.project.repository.IntakeSubmissionRepository;
import com.java.bukae.project.repository.ProductFactSheetRepository;
import com.java.bukae.project.repository.ProjectEventRepository;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ProjectViewRepository;
import com.java.bukae.project.workflow.ProjectWorkflowOutboxService;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitIntakeSignal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ProjectIntakeServiceTest {

    @Mock
    private ProjectRepository projectRepository;
    @Mock
    private ProjectRetentionGuard projectRetentionGuard;
    @Mock
    private ProjectViewRepository projectViewRepository;
    @Mock
    private ProjectEventRepository projectEventRepository;
    @Mock
    private IntakeSubmissionRepository intakeSubmissionRepository;
    @Mock
    private ProductFactSheetRepository productFactSheetRepository;

    @Mock
    private ProjectWorkflowOutboxService projectWorkflowOutboxService;
    @Mock
    private ProductEventRecorder productEventRecorder;
    @Mock
    private ProjectCommandReservationService commandReservationService;

    @InjectMocks
    private ProjectIntakeService projectIntakeService;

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
                                null,
                                "face-cam",
                                null,
                                25,
                                true,
                                "집 거실에서 제품 사용 장면 촬영 가능",
                                "집에서 제품 사용 장면과 패키지 컷",
                                ReferenceUsageMode.STRUCTURE_TRANSFER,
                                "  초반 훅 구조와 장면 전환 리듬  "
                        )
                )
        );

        ArgumentCaptor<ProjectWorkflowSubmitIntakeSignal> signalCaptor =
                ArgumentCaptor.forClass(ProjectWorkflowSubmitIntakeSignal.class);
        ArgumentCaptor<ProductFactSheet> factSheetCaptor = ArgumentCaptor.forClass(ProductFactSheet.class);
        verify(productFactSheetRepository).save(factSheetCaptor.capture());
        verify(projectWorkflowOutboxService).enqueue(signalCaptor.capture());

        assertThat(response.projectStatus()).isEqualTo(ProjectStatus.PLANNING_READY.name());
        assertThat(response.currentStep()).isEqualTo(ProjectCurrentStep.PLANNING.name());
        assertThat(response.productFactSheet()).containsEntry("one_line_intro", "집에서 제품 사용 장면과 패키지 컷");
        assertThat(response.rawFormPayload())
                .containsEntry("reference_usage_mode", "structure_transfer")
                .containsEntry("reference_focus_point", "초반 훅 구조와 장면 전환 리듬");
        assertThat(factSheetCaptor.getValue().getFactSheetPayload()).containsEntry("shoot_environment", "집 거실에서 제품 사용 장면 촬영 가능");
        assertThat(factSheetCaptor.getValue().getFactSheetPayload())
                .containsEntry("reference_usage_mode", "structure_transfer")
                .containsEntry("reference_focus_point", "초반 훅 구조와 장면 전환 리듬");
        assertThat(factSheetCaptor.getValue().getFactSheetPayload()).doesNotContainKey("shoot_planned");
        assertThat(response.normalizedFormPayload()).containsEntry("required_fields_completed", true);
        assertThat(response.normalizedFormPayload()).containsEntry("frontendCategoryKey", "product-promo");
        assertThat(response.normalizedFormPayload()).containsEntry("categoryVariant", "product_promotion");
        assertThat(response.normalizedFormPayload())
                .containsEntry("reference_usage_mode", "structure_transfer")
                .containsEntry("reference_focus_point", "초반 훅 구조와 장면 전환 리듬");
        assertThat(((Map<?, ?>) response.normalizedFormPayload().get("fixed_inputs")).get("shoot_planned")).isEqualTo(true);
        assertThat(((Map<?, ?>) response.normalizedFormPayload().get("fixed_inputs")).get("frontendCategoryKey"))
                .isEqualTo("product-promo");
        assertThat(((Map<?, ?>) response.normalizedFormPayload().get("fixed_inputs")).get("categoryVariant"))
                .isEqualTo("product_promotion");
        assertThat(((Map<?, ?>) response.normalizedFormPayload().get("fixed_inputs")).get("core_material"))
                .isEqualTo("집에서 제품 사용 장면과 패키지 컷");
        assertThat(((Map<?, ?>) response.normalizedFormPayload().get("fixed_inputs")).get("shoot_environment"))
                .isEqualTo("집 거실에서 제품 사용 장면 촬영 가능");
        assertThat(((Map<?, ?>) response.normalizedFormPayload().get("fixed_inputs")).get("reference_usage_mode"))
                .isEqualTo("structure_transfer");
        assertThat(((Map<?, ?>) response.normalizedFormPayload().get("fixed_inputs")).get("reference_focus_point"))
                .isEqualTo("초반 훅 구조와 장면 전환 리듬");
        assertThat(((Map<?, ?>) response.normalizedFormPayload().get("input_quality")).get("completeness_score")).isEqualTo(1.0);
        assertThat(signalCaptor.getValue().category()).isEqualTo("PRODUCT_PROMOTION");
        assertThat(signalCaptor.getValue().normalizedPayload())
                .containsEntry("reference_usage_mode", "structure_transfer")
                .containsEntry("reference_focus_point", "초반 훅 구조와 장면 전환 리듬");
        assertThat(response.normalizedFormPayload()).doesNotContainKey("attemptId");
        assertThat(signalCaptor.getValue().normalizedPayload()).containsKey("attemptId");
    }

    @Test
    @DisplayName("intake 길이 프리셋 상한값은 서버에서 구간 메타데이터로 보강해야 한다")
    void submitIntake_shouldInferDurationRangeMetadataFromPresetUpperBound() {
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
                                null,
                                "face-cam",
                                null,
                                45,
                                true,
                                "집 거실",
                                "제품 사용 장면"
                        )
                )
        );

        assertThat(response.productFactSheet())
                .containsEntry("target_duration_sec", 45)
                .containsEntry("target_duration_min_sec", 30)
                .containsEntry("target_duration_max_sec", 45)
                .containsEntry("target_duration_range_label", "30~45초")
                .containsEntry("target_duration_source", "preset");
        Map<String, Object> fixedInputs = (Map<String, Object>) response.normalizedFormPayload().get("fixed_inputs");
        assertThat(fixedInputs)
                .containsEntry("target_duration_sec", 45)
                .containsEntry("target_duration_min_sec", 30)
                .containsEntry("target_duration_max_sec", 45)
                .containsEntry("target_duration_range_label", "30~45초")
                .containsEntry("target_duration_source", "preset");
    }

    @Test
    @DisplayName("reference_template 선택 intake는 실제 제출을 만들고 planning 단계로 전이하며 선택 메타데이터를 보존해야 한다")
    void submitIntake_shouldAdvanceToPlanningAndPreserveReferenceTemplateSelection() {
        UUID userId = UUID.randomUUID();
        UUID preparationId = UUID.randomUUID();
        Project project = Project.create(userId, "테스트");
        project.updateCategory(ContentCategory.PRODUCT_PROMOTION);
        project.updateStatus(ProjectStatus.INTAKE_READY, ProjectCurrentStep.INTAKE_FORM);
        Map<String, Object> referenceTemplatePayload = Map.of(
                "hook_slot", "문제 제기형",
                "cta_slot", "상세페이지 클릭"
        );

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
                                "face-cam",
                                null,
                                30,
                                false,
                                null,
                                "레퍼런스 템플릿 기반 제품 소개",
                                ReferenceUsageMode.STRUCTURE_TRANSFER,
                                "템플릿 구조와 CTA 흐름",
                                SelectedCreationMode.REFERENCE_TEMPLATE,
                                preparationId,
                                referenceTemplatePayload
                        )
                )
        );

        ArgumentCaptor<ProjectWorkflowSubmitIntakeSignal> signalCaptor =
                ArgumentCaptor.forClass(ProjectWorkflowSubmitIntakeSignal.class);
        verify(projectWorkflowOutboxService).enqueue(signalCaptor.capture());

        assertThat(response.projectStatus()).isEqualTo(ProjectStatus.PLANNING_READY.name());
        assertThat(response.currentStep()).isEqualTo(ProjectCurrentStep.PLANNING.name());
        assertThat(response.rawFormPayload())
                .containsEntry("selectedCreationMode", "reference_template")
                .containsEntry("selected_creation_mode", "reference_template")
                .containsEntry("referenceTemplatePreparationId", preparationId.toString())
                .containsEntry("reference_template_preparation_id", preparationId.toString())
                .containsEntry("referenceTemplatePayload", referenceTemplatePayload)
                .containsEntry("reference_template_payload", referenceTemplatePayload);
        assertThat(response.normalizedFormPayload())
                .containsEntry("selectedCreationMode", "reference_template")
                .containsEntry("selected_creation_mode", "reference_template")
                .containsEntry("referenceTemplatePreparationId", preparationId.toString())
                .containsEntry("reference_template_preparation_id", preparationId.toString())
                .containsEntry("referenceTemplatePayload", referenceTemplatePayload)
                .containsEntry("reference_template_payload", referenceTemplatePayload);
        assertThat((Map<String, Object>) response.normalizedFormPayload().get("fixed_inputs"))
                .containsEntry("selected_creation_mode", "reference_template")
                .containsEntry("reference_template_preparation_id", preparationId.toString());
        assertThat(signalCaptor.getValue().normalizedPayload())
                .containsEntry("selected_creation_mode", "reference_template")
                .containsEntry("reference_template_preparation_id", preparationId.toString())
                .containsEntry("reference_template_payload", referenceTemplatePayload);
    }

    @Test
    @DisplayName("이미 제출된 동일 intake 재요청은 기존 intake를 반환하고 signal을 다시 보내지 않아야 한다")
    void submitIntake_shouldReturnExistingIntakeForDuplicateSubmittedPayload() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "테스트");
        project.updateCategory(ContentCategory.PRODUCT_PROMOTION);
        project.updateStatus(ProjectStatus.PLANNING_READY, ProjectCurrentStep.PLANNING);
        Map<String, Object> rawPayload = new LinkedHashMap<>();
        rawPayload.put("category", "PRODUCT_PROMOTION");
        rawPayload.put("frontendCategoryKey", "product-promo");
        rawPayload.put("frontend_category_key", "product-promo");
        rawPayload.put("categoryVariant", "product_promotion");
        rawPayload.put("category_variant", "product_promotion");
        rawPayload.put("category_custom", null);
        rawPayload.put("face_exposure_plan", "face-cam");
        rawPayload.put("face_exposure_custom", null);
        rawPayload.put("target_duration_sec", 25);
        rawPayload.put("shoot_planned", true);
        rawPayload.put("shoot_environment", "집 거실에서 제품 사용 장면 촬영 가능");
        rawPayload.put("core_material", "집에서 제품 사용 장면과 패키지 컷");
        rawPayload.put("reference_usage_mode", "inspiration_only");
        rawPayload.put("reference_focus_point", null);
        IntakeSubmission latestIntake = IntakeSubmission.create(
                project.getProjectId(),
                ContentCategory.PRODUCT_PROMOTION,
                1,
                rawPayload,
                Map.of("required_fields_completed", true)
        );
        setAuditFields(latestIntake);
        ProductFactSheet productFactSheet = ProductFactSheet.create(
                project.getProjectId(),
                latestIntake.getIntakeSubmissionId(),
                ContentCategory.PRODUCT_PROMOTION,
                Map.of("one_line_intro", "집에서 제품 사용 장면과 패키지 컷")
        );
        setAuditFields(productFactSheet);

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(intakeSubmissionRepository.findTopByProjectIdOrderByVersionNoDesc(project.getProjectId()))
                .willReturn(Optional.of(latestIntake));
        given(productFactSheetRepository.findTopByProjectIdOrderByCreatedAtDesc(project.getProjectId()))
                .willReturn(Optional.of(productFactSheet));

        IntakeResponse response = projectIntakeService.submitIntake(
                project.getProjectId(),
                userId,
                new SubmitIntakeRequest(
                        "PRODUCT_PROMOTION",
                        new SubmitIntakeRequest.IntakePayload(
                                null,
                                "face-cam",
                                null,
                                25,
                                true,
                                "집 거실에서 제품 사용 장면 촬영 가능",
                                "집에서 제품 사용 장면과 패키지 컷"
                        )
                )
        );

        assertThat(response.intakeSubmissionId()).isEqualTo(latestIntake.getIntakeSubmissionId());
        assertThat(response.projectStatus()).isEqualTo(ProjectStatus.PLANNING_READY.name());
        verify(intakeSubmissionRepository, never()).save(any());
        verify(productFactSheetRepository, never()).save(any());
        verify(projectWorkflowOutboxService, never()).enqueue(any(ProjectWorkflowSubmitIntakeSignal.class));
    }

    @Test
    @DisplayName("기존 raw payload에 레퍼런스 필드가 없어도 기본값으로 정규화해 중복 intake로 처리해야 한다")
    void submitIntake_shouldCanonicalizeMissingReferenceFieldsForDuplicateComparison() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "테스트");
        project.updateCategory(ContentCategory.PRODUCT_PROMOTION);
        project.updateStatus(ProjectStatus.PLANNING_READY, ProjectCurrentStep.PLANNING);
        Map<String, Object> legacyRawPayload = new LinkedHashMap<>();
        legacyRawPayload.put("category", "PRODUCT_PROMOTION");
        legacyRawPayload.put("frontendCategoryKey", "product-promo");
        legacyRawPayload.put("frontend_category_key", "product-promo");
        legacyRawPayload.put("categoryVariant", "product_promotion");
        legacyRawPayload.put("category_variant", "product_promotion");
        legacyRawPayload.put("category_custom", null);
        legacyRawPayload.put("face_exposure_plan", "face-cam");
        legacyRawPayload.put("face_exposure_custom", null);
        legacyRawPayload.put("target_duration_sec", 25);
        legacyRawPayload.put("shoot_planned", true);
        legacyRawPayload.put("shoot_environment", "집 거실에서 제품 사용 장면 촬영 가능");
        legacyRawPayload.put("core_material", "집에서 제품 사용 장면과 패키지 컷");
        IntakeSubmission latestIntake = IntakeSubmission.create(
                project.getProjectId(),
                ContentCategory.PRODUCT_PROMOTION,
                1,
                legacyRawPayload,
                Map.of("required_fields_completed", true)
        );
        setAuditFields(latestIntake);
        ProductFactSheet productFactSheet = ProductFactSheet.create(
                project.getProjectId(),
                latestIntake.getIntakeSubmissionId(),
                ContentCategory.PRODUCT_PROMOTION,
                Map.of("one_line_intro", "집에서 제품 사용 장면과 패키지 컷")
        );
        setAuditFields(productFactSheet);

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(intakeSubmissionRepository.findTopByProjectIdOrderByVersionNoDesc(project.getProjectId()))
                .willReturn(Optional.of(latestIntake));
        given(productFactSheetRepository.findTopByProjectIdOrderByCreatedAtDesc(project.getProjectId()))
                .willReturn(Optional.of(productFactSheet));

        IntakeResponse response = projectIntakeService.submitIntake(
                project.getProjectId(),
                userId,
                new SubmitIntakeRequest(
                        "PRODUCT_PROMOTION",
                        new SubmitIntakeRequest.IntakePayload(
                                null,
                                "face-cam",
                                null,
                                25,
                                true,
                                "집 거실에서 제품 사용 장면 촬영 가능",
                                "집에서 제품 사용 장면과 패키지 컷"
                        )
                )
        );

        assertThat(response.intakeSubmissionId()).isEqualTo(latestIntake.getIntakeSubmissionId());
        verify(intakeSubmissionRepository, never()).save(any());
        verify(productFactSheetRepository, never()).save(any());
        verify(projectWorkflowOutboxService, never()).enqueue(any(ProjectWorkflowSubmitIntakeSignal.class));
    }

    @Test
    @DisplayName("프론트 카테고리 key는 Spring에서 개별 카테고리로 보존하고 필드는 공통 구조로 정규화한다")
    void submitIntake_shouldPreserveFrontendCategoryVariantWithUnifiedFields() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "테스트");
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
                        "self-narrative",
                        new SubmitIntakeRequest.IntakePayload(
                                null,
                                "face-cam",
                                null,
                                30,
                                true,
                                "책상 앞에서 직접 이야기 가능",
                                "대학생 창업 실패 후 첫 매출 경험"
                        )
                )
        );

        ArgumentCaptor<ProjectWorkflowSubmitIntakeSignal> signalCaptor =
                ArgumentCaptor.forClass(ProjectWorkflowSubmitIntakeSignal.class);
        verify(projectWorkflowOutboxService).enqueue(signalCaptor.capture());

        assertThat(project.getCategory()).isEqualTo(ContentCategory.SELF_NARRATIVE);
        assertThat(response.category()).isEqualTo("SELF_NARRATIVE");
        assertThat(response.normalizedFormPayload()).containsEntry("category", "SELF_NARRATIVE");
        assertThat(response.normalizedFormPayload()).containsEntry("frontendCategoryKey", "self-narrative");
        assertThat(response.normalizedFormPayload()).containsEntry("categoryVariant", "self_narrative");
        assertThat(response.normalizedFormPayload()).containsKeys(
                "required_fields_completed",
                "missing_fields",
                "raw_input_summary",
                "input_quality",
                "fixed_inputs"
        );
        assertThat(response.productFactSheet()).containsEntry("frontendCategoryKey", "self-narrative");
        assertThat(response.productFactSheet()).containsEntry("categoryVariant", "self_narrative");
        assertThat(signalCaptor.getValue().category()).isEqualTo("SELF_NARRATIVE");
        assertThat(signalCaptor.getValue().normalizedPayload()).containsEntry("frontendCategoryKey", "self-narrative");
        assertThat(response.normalizedFormPayload()).doesNotContainKey("attemptId");
        assertThat(signalCaptor.getValue().normalizedPayload()).containsKey("attemptId");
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
                                null,
                                null,
                                null,
                                true,
                                null,
                                null
                        )
                )
        );

        assertThat(response.normalizedFormPayload()).containsEntry("required_fields_completed", false);
        assertThat((List<String>) response.normalizedFormPayload().get("missing_fields"))
                .contains("face_exposure_plan", "target_duration_sec", "shoot_environment", "core_material")
                .doesNotContain("shoot_planned");
        Map<String, Object> inputQuality = (Map<String, Object>) response.productFactSheet().get("input_quality");
        assertThat(inputQuality.get("has_target_duration")).isEqualTo(false);
        assertThat(response.productFactSheet()).containsEntry("target_duration_sec", 60);
        assertThat(inputQuality).doesNotContainKey("has_shoot_plan");
        assertThat(response.rawFormPayload()).containsEntry("reference_usage_mode", "inspiration_only");
        assertThat(response.rawFormPayload()).containsEntry("reference_focus_point", null);
        assertThat(response.normalizedFormPayload()).containsEntry("reference_usage_mode", "inspiration_only");
        assertThat(response.normalizedFormPayload()).containsEntry("reference_focus_point", null);
        assertThat((List<String>) response.productFactSheet().get("strategic_gaps"))
                .contains("face_exposure_plan", "target_duration_sec", "shoot_environment", "core_material");
    }

    @Test
    @DisplayName("intake 제출은 category를 함께 확정할 수 있어야 한다")
    void submitIntake_shouldSetCategoryWhenMissing() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "테스트");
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
                                null,
                                null,
                                15,
                                false,
                                null,
                                "핵심 소재"
                        )
                )
        );

        assertThat(project.getCategory()).isEqualTo(ContentCategory.PRODUCT_PROMOTION);
        assertThat(response.category()).isEqualTo("PRODUCT_PROMOTION");
    }

    @Test
    @DisplayName("상품홍보 source 텍스트는 backend에서 분류하지 않고 raw fact sheet로 보존한다")
    void submitIntake_shouldPreserveProductPromotionSourceWithoutHeuristicPrefill() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "테스트");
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
                                "no-face",
                                null,
                                15,
                                false,
                                null,
                                "로보락 Q Revo S\n반려동물 털 청소가 고민인 맞벌이 부부 대상\n실사용 영상, 앱 화면 녹화, 전후 비교 가능\n상세페이지 링크 클릭 유도"
                        )
                )
        );

        assertThat(response.productFactSheet()).containsEntry("product_name", null);
        assertThat(response.productFactSheet()).containsEntry("target_customer", null);
        assertThat(response.productFactSheet()).containsEntry("cta_goal", null);
        assertThat((List<String>) response.productFactSheet().get("proof_points")).isEmpty();
        assertThat(response.productFactSheet()).containsEntry(
                "core_material",
                "로보락 Q Revo S\n반려동물 털 청소가 고민인 맞벌이 부부 대상\n실사용 영상, 앱 화면 녹화, 전후 비교 가능\n상세페이지 링크 클릭 유도"
        );
    }

    private void setAuditFields(Object entity) {
        org.springframework.test.util.ReflectionTestUtils.setField(entity, "createdAt", LocalDateTime.now());
        org.springframework.test.util.ReflectionTestUtils.setField(entity, "updatedAt", LocalDateTime.now());
    }
}
