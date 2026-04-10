package com.java.bukae.project.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.dto.request.SelectCategoryRequest;
import com.java.bukae.project.dto.request.SubmitIntakeRequest;
import com.java.bukae.project.dto.response.CategorySelectionResponse;
import com.java.bukae.project.dto.response.IntakeResponse;
import com.java.bukae.project.entity.ContentCategory;
import com.java.bukae.project.entity.IntakeSubmission;
import com.java.bukae.project.entity.ProductFactSheet;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectCurrentStep;
import com.java.bukae.project.entity.ProjectEvent;
import com.java.bukae.project.entity.ProjectEventType;
import com.java.bukae.project.entity.ProjectStatus;
import com.java.bukae.project.entity.ProjectView;
import com.java.bukae.project.repository.IntakeSubmissionRepository;
import com.java.bukae.project.repository.ProductFactSheetRepository;
import com.java.bukae.project.repository.ProjectEventRepository;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ProjectViewRepository;
import com.java.bukae.project.repository.ReferenceSelectionRepository;
import com.java.bukae.project.workflow.TemporalWorkflowGateway;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSelectCategorySignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitIntakeSignal;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProjectIntakeService {

    private final ProjectRepository projectRepository;
    private final ProjectViewRepository projectViewRepository;
    private final ProjectEventRepository projectEventRepository;
    private final ReferenceSelectionRepository referenceSelectionRepository;
    private final IntakeSubmissionRepository intakeSubmissionRepository;
    private final ProductFactSheetRepository productFactSheetRepository;
    private final TemporalWorkflowGateway temporalWorkflowGateway;

    @Transactional
    public CategorySelectionResponse selectCategory(
            UUID projectId,
            UUID userId,
            SelectCategoryRequest request
    ) {
        Project project = findOwnedProjectOrThrow(projectId, userId);
        validateCategorySelectionAllowed(projectId, project);

        ContentCategory category = parseCategory(request.category());
        project.updateCategory(category);
        project.updateStatus(ProjectStatus.INTAKE_READY, ProjectCurrentStep.INTAKE_FORM);
        projectRepository.save(project);

        ProjectView projectView = projectViewRepository.findById(projectId)
                .orElseGet(() -> ProjectView.from(project));
        projectView.syncFromProject(project);
        projectView.clearFailure();
        projectView.updateSummaries(null, null, "카테고리 선택이 완료되었습니다. 폼 입력을 진행해 주세요.");
        projectViewRepository.save(projectView);

        projectEventRepository.save(ProjectEvent.create(
                projectId,
                ProjectEventType.CATEGORY_SELECTED,
                "카테고리가 선택되었습니다.",
                Map.of("category", category.name())
        ));

        temporalWorkflowGateway.selectCategory(new ProjectWorkflowSelectCategorySignal(
                projectId,
                category.name()
        ));

        log.info("카테고리 선택 완료: project_id={}, category={}", projectId, category);

        return new CategorySelectionResponse(
                projectId,
                category.name(),
                project.getStatus().name(),
                project.getCurrentStep().name()
        );
    }

    @Transactional
    public IntakeResponse submitIntake(
            UUID projectId,
            UUID userId,
            SubmitIntakeRequest request
    ) {
        Project project = findOwnedProjectOrThrow(projectId, userId);
        validateIntakeSubmissionAllowed(project);

        ContentCategory category = parseCategory(request.category());
        if (project.getCategory() == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "카테고리를 먼저 선택해야 합니다.");
        }
        if (project.getCategory() != category) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "선택된 카테고리와 제출된 카테고리가 다릅니다.");
        }
        SubmitIntakeRequest.IntakePayload payload = request.payload();
        Map<String, Object> rawPayload = buildRawPayload(payload);
        Map<String, Object> normalizedPayload = buildNormalizedPayload(category, payload, projectId);
        Map<String, Object> factSheetPayload = buildProductFactSheetPayload(payload);

        int nextVersionNo = intakeSubmissionRepository.findTopByProjectIdOrderByVersionNoDesc(projectId)
                .map(IntakeSubmission::getVersionNo)
                .orElse(0) + 1;

        IntakeSubmission intakeSubmission = IntakeSubmission.create(
                projectId,
                category,
                nextVersionNo,
                rawPayload,
                normalizedPayload
        );
        intakeSubmissionRepository.save(intakeSubmission);

        ProductFactSheet productFactSheet = ProductFactSheet.create(
                projectId,
                intakeSubmission.getIntakeSubmissionId(),
                category,
                factSheetPayload
        );
        productFactSheetRepository.save(productFactSheet);

        project.updateStatus(ProjectStatus.PLANNING_READY, ProjectCurrentStep.PLANNING);
        projectRepository.save(project);

        ProjectView projectView = projectViewRepository.findById(projectId)
                .orElseGet(() -> ProjectView.from(project));
        projectView.syncFromProject(project);
        projectView.clearFailure();
        projectView.updateSummaries(null, null, "intake 제출이 완료되었습니다. Planning 단계로 이동할 수 있습니다.");
        projectViewRepository.save(projectView);

        projectEventRepository.save(ProjectEvent.create(
                projectId,
                ProjectEventType.INTAKE_SUBMITTED,
                "intake 폼이 제출되었습니다.",
                Map.of(
                        "category", category.name(),
                        "intakeSubmissionId", intakeSubmission.getIntakeSubmissionId().toString(),
                        "versionNo", nextVersionNo
                )
        ));

        temporalWorkflowGateway.submitIntake(new ProjectWorkflowSubmitIntakeSignal(
                projectId,
                intakeSubmission.getIntakeSubmissionId(),
                category.name(),
                normalizedPayload
        ));

        log.info("intake 제출 완료: project_id={}, intake_submission_id={}, version_no={}",
                projectId, intakeSubmission.getIntakeSubmissionId(), nextVersionNo);

        return IntakeResponse.from(
                projectId,
                project.getStatus().name(),
                project.getCurrentStep().name(),
                intakeSubmission,
                productFactSheet
        );
    }

    public IntakeResponse getLatestIntake(UUID projectId, UUID userId) {
        Project project = findOwnedProjectOrThrow(projectId, userId);

        IntakeSubmission intakeSubmission = intakeSubmissionRepository.findTopByProjectIdOrderByVersionNoDesc(projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "아직 제출된 intake가 없습니다."));
        ProductFactSheet productFactSheet = productFactSheetRepository.findTopByProjectIdOrderByCreatedAtDesc(projectId)
                .orElse(null);

        return IntakeResponse.from(
                projectId,
                project.getStatus().name(),
                project.getCurrentStep().name(),
                intakeSubmission,
                productFactSheet
        );
    }

    private Project findOwnedProjectOrThrow(UUID projectId, UUID userId) {
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "프로젝트를 찾을 수 없습니다."));

        if (!project.getUserId().equals(userId)) {
            log.warn("프로젝트 접근 차단: project_id={}, requester={}, owner={}",
                    projectId, userId, project.getUserId());
            throw new BusinessException(ErrorCode.ACCESS_DENIED, "해당 프로젝트에 접근할 권한이 없습니다.");
        }

        return project;
    }

    private void validateCategorySelectionAllowed(UUID projectId, Project project) {
        if (referenceSelectionRepository.findTopByProjectIdOrderByCreatedAtDesc(projectId).isEmpty()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "참고 요소 선택 이후에만 카테고리를 선택할 수 있습니다.");
        }
        if (project.getStatus() == ProjectStatus.PLANNING_READY
                || project.getStatus() == ProjectStatus.PLANNING_IN_PROGRESS
                || project.getStatus() == ProjectStatus.BRIEF_REVIEW_READY
                || project.getStatus() == ProjectStatus.BRIEF_APPROVED
                || project.getStatus() == ProjectStatus.GENERATION_IN_PROGRESS
                || project.getStatus() == ProjectStatus.COMPLETED) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "현재 단계에서는 카테고리를 변경할 수 없습니다.");
        }
    }

    private void validateIntakeSubmissionAllowed(Project project) {
        if (project.getCategory() == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "카테고리를 먼저 선택해야 합니다.");
        }
        if (project.getStatus() != ProjectStatus.INTAKE_READY && !isRetryableIntakeFailure(project)) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "현재 단계에서는 intake를 제출할 수 없습니다.");
        }
    }

    private boolean isRetryableIntakeFailure(Project project) {
        if (project.getStatus() != ProjectStatus.FAILED || project.getCurrentStep() != ProjectCurrentStep.INTAKE_FORM) {
            return false;
        }
        ProjectView projectView = projectViewRepository.findById(project.getProjectId()).orElse(null);
        return projectView != null
                && Boolean.TRUE.equals(projectView.getLastFailureRetryable())
                && "intake".equalsIgnoreCase(projectView.getLastFailureSource());
    }

    private ContentCategory parseCategory(String rawCategory) {
        try {
            return ContentCategory.valueOf(rawCategory.trim().toUpperCase());
        } catch (Exception ex) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "지원하지 않는 카테고리입니다.");
        }
    }

    private Map<String, Object> buildRawPayload(SubmitIntakeRequest.IntakePayload payload) {
        Map<String, Object> raw = new LinkedHashMap<>();
        raw.put("product_url", trimToNull(payload.productUrl()));
        raw.put("product_name", trimToNull(payload.productName()));
        raw.put("one_line_intro", trimToNull(payload.oneLineIntro()));
        raw.put("core_problem", trimToNull(payload.coreProblem()));
        raw.put("core_benefits", normalizeStringList(payload.coreBenefits()));
        raw.put("proof_points", normalizeStringList(payload.proofPoints()));
        raw.put("price_or_offer", trimToNull(payload.priceOrOffer()));
        raw.put("target_customer", trimToNull(payload.targetCustomer()));
        raw.put("cta_goal", trimToNull(payload.ctaGoal()));
        raw.put("face_exposure_plan", trimToNull(payload.faceExposurePlan()));
        raw.put("narration_style", trimToNull(payload.narrationStyle()));
        raw.put("target_duration_sec", payload.targetDurationSec());
        raw.put("upload_platforms", normalizeStringList(payload.uploadPlatforms()));
        raw.put("shoot_planned", payload.shootPlanned());
        raw.put("shoot_environment", trimToNull(payload.shootEnvironment()));
        raw.put("must_include_phrases", normalizeStringList(payload.mustIncludePhrases()));
        raw.put("avoid_phrases", normalizeStringList(payload.avoidPhrases()));
        return raw;
    }

    private Map<String, Object> buildNormalizedPayload(
            ContentCategory category,
            SubmitIntakeRequest.IntakePayload payload,
            UUID projectId
    ) {
        int intakeVersionNo = intakeSubmissionRepository.findTopByProjectIdOrderByVersionNoDesc(projectId)
                .map(IntakeSubmission::getVersionNo)
                .orElse(0) + 1;

        Map<String, Object> normalized = new LinkedHashMap<>();
        List<String> missingFields = determineStrategicMissingFields(payload);
        normalized.put("category", category.name());
        normalized.put("intake_version_no", intakeVersionNo);
        normalized.put("required_fields_completed", missingFields.isEmpty());
        normalized.put("missing_fields", missingFields);
        normalized.put("raw_input_summary", buildRawInputSummary(payload));
        normalized.put("input_quality", buildInputQualityPayload(payload, missingFields));
        normalized.put("fixed_inputs", buildFixedInputPayload(payload));
        return normalized;
    }

    private Map<String, Object> buildProductFactSheetPayload(SubmitIntakeRequest.IntakePayload payload) {
        Map<String, Object> factSheet = new LinkedHashMap<>();
        List<String> missingFields = determineStrategicMissingFields(payload);
        factSheet.put("product_name", trimToNull(payload.productName()));
        factSheet.put("product_url", trimToNull(payload.productUrl()));
        factSheet.put("one_line_intro", trimToNull(payload.oneLineIntro()));
        factSheet.put("core_problem", trimToNull(payload.coreProblem()));
        factSheet.put("core_benefits", normalizeStringList(payload.coreBenefits()));
        factSheet.put("proof_points", normalizeStringList(payload.proofPoints()));
        factSheet.put("price_or_offer", trimToNull(payload.priceOrOffer()));
        factSheet.put("target_customer", trimToNull(payload.targetCustomer()));
        factSheet.put("cta_goal", trimToNull(payload.ctaGoal()));
        factSheet.put("face_exposure_plan", defaultIfBlank(payload.faceExposurePlan(), "optional"));
        factSheet.put("narration_style", defaultIfBlank(payload.narrationStyle(), "voiceover"));
        factSheet.put("target_duration_sec", payload.targetDurationSec() != null ? payload.targetDurationSec() : 25);
        factSheet.put("upload_platforms", normalizeStringList(payload.uploadPlatforms()));
        factSheet.put("shoot_planned", payload.shootPlanned());
        factSheet.put("shoot_environment", trimToNull(payload.shootEnvironment()));
        factSheet.put("must_include_phrases", normalizeStringList(payload.mustIncludePhrases()));
        factSheet.put("avoid_phrases", normalizeStringList(payload.avoidPhrases()));
        factSheet.put("strategic_gaps", missingFields);
        factSheet.put("input_quality", buildInputQualityPayload(payload, missingFields));
        return factSheet;
    }

    private List<String> determineStrategicMissingFields(SubmitIntakeRequest.IntakePayload payload) {
        List<String> missingFields = new java.util.ArrayList<>();
        if (trimToNull(payload.faceExposurePlan()) == null) {
            missingFields.add("face_exposure_plan");
        }
        if (payload.targetDurationSec() == null) {
            missingFields.add("target_duration_sec");
        }
        if (normalizeStringList(payload.uploadPlatforms()).isEmpty()) {
            missingFields.add("upload_platforms");
        }
        if (payload.shootPlanned() == null) {
            missingFields.add("shoot_planned");
        }
        if (Boolean.TRUE.equals(payload.shootPlanned()) && trimToNull(payload.shootEnvironment()) == null) {
            missingFields.add("shoot_environment");
        }
        return missingFields;
    }

    private String buildRawInputSummary(SubmitIntakeRequest.IntakePayload payload) {
        List<String> parts = new java.util.ArrayList<>();
        if (trimToNull(payload.productName()) != null) {
            parts.add(payload.productName().trim());
        }
        if (trimToNull(payload.targetCustomer()) != null) {
            parts.add(payload.targetCustomer().trim());
        }
        if (!normalizeStringList(payload.uploadPlatforms()).isEmpty()) {
            parts.add(String.join("/", normalizeStringList(payload.uploadPlatforms())));
        }
        return String.join(", ", parts);
    }

    private Map<String, Object> buildInputQualityPayload(
            SubmitIntakeRequest.IntakePayload payload,
            List<String> missingFields
    ) {
        int totalStrategicFields = 4 + (Boolean.TRUE.equals(payload.shootPlanned()) ? 1 : 0);
        int completedFields = totalStrategicFields - missingFields.size();
        List<String> defaultsUsed = new java.util.ArrayList<>();
        if (trimToNull(payload.faceExposurePlan()) == null) {
            defaultsUsed.add("face_exposure_plan");
        }
        if (trimToNull(payload.narrationStyle()) == null) {
            defaultsUsed.add("narration_style");
        }
        if (payload.targetDurationSec() == null) {
            defaultsUsed.add("target_duration_sec");
        }
        if (normalizeStringList(payload.uploadPlatforms()).isEmpty()) {
            defaultsUsed.add("upload_platforms");
        }
        if (payload.shootPlanned() == null) {
            defaultsUsed.add("shoot_planned");
        }
        if (Boolean.TRUE.equals(payload.shootPlanned()) && trimToNull(payload.shootEnvironment()) == null) {
            defaultsUsed.add("shoot_environment");
        }
        Map<String, Object> quality = new LinkedHashMap<>();
        quality.put("completeness_score", Math.round((completedFields / (double) totalStrategicFields) * 100.0) / 100.0);
        quality.put("has_face_plan", trimToNull(payload.faceExposurePlan()) != null);
        quality.put("has_target_duration", payload.targetDurationSec() != null);
        quality.put("has_upload_platforms", !normalizeStringList(payload.uploadPlatforms()).isEmpty());
        quality.put("has_shoot_plan", payload.shootPlanned() != null);
        quality.put("has_shoot_environment", !Boolean.TRUE.equals(payload.shootPlanned()) || trimToNull(payload.shootEnvironment()) != null);
        quality.put("defaults_used", defaultsUsed);
        quality.put("followup_slots", missingFields);
        return quality;
    }

    private Map<String, Object> buildFixedInputPayload(SubmitIntakeRequest.IntakePayload payload) {
        Map<String, Object> fixedInputs = new LinkedHashMap<>();
        fixedInputs.put("face_exposure_plan", trimToNull(payload.faceExposurePlan()));
        fixedInputs.put("target_duration_sec", payload.targetDurationSec());
        fixedInputs.put("upload_platforms", normalizeStringList(payload.uploadPlatforms()));
        fixedInputs.put("shoot_planned", payload.shootPlanned());
        fixedInputs.put("shoot_environment", trimToNull(payload.shootEnvironment()));
        return fixedInputs;
    }

    private List<String> normalizeStringList(List<String> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        return values.stream()
                .filter(value -> value != null && !value.isBlank())
                .map(String::trim)
                .toList();
    }

    private String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String defaultIfBlank(String value, String defaultValue) {
        String normalized = trimToNull(value);
        return normalized != null ? normalized : defaultValue;
    }
}
