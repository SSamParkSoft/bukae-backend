package com.java.bukae.project.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.observability.service.ProductEventRecorder;
import com.java.bukae.project.dto.request.SubmitIntakeRequest;
import com.java.bukae.project.dto.response.IntakeResponse;
import com.java.bukae.project.entity.BenchmarkAnalysisStatus;
import com.java.bukae.project.entity.ContentCategory;
import com.java.bukae.project.entity.IntakeSubmission;
import com.java.bukae.project.entity.ProductFactSheet;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectCurrentStep;
import com.java.bukae.project.entity.ProjectEvent;
import com.java.bukae.project.entity.ProjectEventType;
import com.java.bukae.project.entity.ProjectStatus;
import com.java.bukae.project.entity.ProjectView;
import com.java.bukae.project.entity.ReferenceUsageMode;
import com.java.bukae.project.entity.SelectedCreationMode;
import com.java.bukae.project.repository.IntakeSubmissionRepository;
import com.java.bukae.project.repository.BenchmarkAnalysisRepository;
import com.java.bukae.project.repository.ProductFactSheetRepository;
import com.java.bukae.project.repository.ProjectEventRepository;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ProjectViewRepository;
import com.java.bukae.project.workflow.ProjectWorkflowOutboxService;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitIntakeSignal;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProjectIntakeService {
    private static final int DEFAULT_TARGET_DURATION_SEC = 60;

    private final ProjectRepository projectRepository;
    private final ProjectViewRepository projectViewRepository;
    private final ProjectEventRepository projectEventRepository;
    private final BenchmarkAnalysisRepository benchmarkAnalysisRepository;
    private final IntakeSubmissionRepository intakeSubmissionRepository;
    private final ProductFactSheetRepository productFactSheetRepository;
    private final ProjectWorkflowOutboxService projectWorkflowOutboxService;
    private final ProductEventRecorder productEventRecorder;
    private final ProjectCommandReservationService commandReservationService;

    @Transactional
    public IntakeResponse submitIntake(
            UUID projectId,
            UUID userId,
            SubmitIntakeRequest request
    ) {
        Project project = findOwnedProjectOrThrow(projectId, userId);
        ContentCategory category = parseCategory(request.category());
        SubmitIntakeRequest.IntakePayload payload = request.payload();
        Map<String, Object> rawPayload = buildRawPayload(category, payload);

        if (!isIntakeSubmissionAllowed(project)) {
            IntakeResponse duplicateResponse = resolveDuplicateSubmittedIntake(project, category, rawPayload);
            if (duplicateResponse != null) {
                log.info("intake 중복 제출 요청 무시: project_id={}, category={}", projectId, category.canonicalName());
                return duplicateResponse;
            }
            validateIntakeSubmissionAllowed(project);
        }

        if (project.getCategory() != null && project.getCategory() != category) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "선택된 카테고리와 제출된 카테고리가 다릅니다.");
        }
        commandReservationService.reserveOrThrow(
                projectId,
                userId,
                "submit_intake",
                Map.of(
                        "category", category.canonicalName(),
                        "rawPayload", rawPayload
                )
        );
        if (project.getCategory() == null) {
            project.updateCategory(category);
            projectEventRepository.save(ProjectEvent.create(
                    projectId,
                    ProjectEventType.CATEGORY_SELECTED,
                    "기획 프리세팅 제출과 함께 카테고리가 확정되었습니다.",
                    Map.of(
                            "category", category.canonicalName(),
                            "frontendCategoryKey", category.frontendCategoryKey(),
                            "categoryVariant", category.planningVariantKey()
                    )
            ));
            productEventRecorder.recordProjectEvent(
                    "category:select",
                    userId,
                    projectId,
                    project.getCurrentStep().name(),
                    category.canonicalName(),
                    Map.of(
                            "frontend_category_key", category.frontendCategoryKey(),
                            "category_variant", category.planningVariantKey()
                )
            );
        }
        Map<String, Object> normalizedPayload = buildNormalizedPayload(category, payload, projectId);
        Map<String, Object> workflowPayload = new LinkedHashMap<>(normalizedPayload);
        workflowPayload.put("attemptId", UUID.randomUUID().toString());
        Map<String, Object> factSheetPayload = buildProductFactSheetPayload(category, payload);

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
                        "category", category.canonicalName(),
                        "frontendCategoryKey", category.frontendCategoryKey(),
                        "categoryVariant", category.planningVariantKey(),
                        "intakeSubmissionId", intakeSubmission.getIntakeSubmissionId().toString(),
                        "versionNo", nextVersionNo
                )
        ));
        productEventRecorder.recordProjectEvent(
                "intake:form_submit",
                userId,
                projectId,
                project.getCurrentStep().name(),
                category.canonicalName(),
                Map.of(
                        "frontend_category_key", category.frontendCategoryKey(),
                        "category_variant", category.planningVariantKey(),
                        "intake_submission_id", intakeSubmission.getIntakeSubmissionId().toString(),
                        "version_no", nextVersionNo,
                        "normalized_field_count", normalizedPayload.size()
                )
        );

        projectWorkflowOutboxService.enqueue(new ProjectWorkflowSubmitIntakeSignal(
                projectId,
                intakeSubmission.getIntakeSubmissionId(),
                category.canonicalName(),
                workflowPayload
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

    private void validateIntakeSubmissionAllowed(Project project) {
        if (!isIntakeSubmissionAllowed(project)) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "현재 단계에서는 intake를 제출할 수 없습니다.");
        }
    }

    private boolean isIntakeSubmissionAllowed(Project project) {
        return project.getStatus() == ProjectStatus.INTAKE_READY || isRetryableIntakeFailure(project);
    }

    private IntakeResponse resolveDuplicateSubmittedIntake(
            Project project,
            ContentCategory category,
            Map<String, Object> rawPayload
    ) {
        if (project.getCurrentStep() != ProjectCurrentStep.PLANNING
                || project.getCategory() != category) {
            return null;
        }
        IntakeSubmission latestIntake = intakeSubmissionRepository.findTopByProjectIdOrderByVersionNoDesc(project.getProjectId())
                .orElse(null);
        if (latestIntake == null
                || latestIntake.getCategory() != category
                || !canonicalizeRawPayloadForDuplicate(rawPayload).equals(
                        canonicalizeRawPayloadForDuplicate(latestIntake.getRawFormPayload()))) {
            return null;
        }
        ProductFactSheet productFactSheet = productFactSheetRepository.findTopByProjectIdOrderByCreatedAtDesc(project.getProjectId())
                .orElse(null);
        return IntakeResponse.from(
                project.getProjectId(),
                project.getStatus().name(),
                project.getCurrentStep().name(),
                latestIntake,
                productFactSheet
        );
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
            return ContentCategory.fromRaw(rawCategory);
        } catch (Exception ex) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "지원하지 않는 카테고리입니다.");
        }
    }

    private Map<String, Object> buildRawPayload(
            ContentCategory category,
            SubmitIntakeRequest.IntakePayload payload
    ) {
        Map<String, Object> raw = new LinkedHashMap<>();
        putCategoryMetadata(raw, category);
        raw.put("category_custom", trimToNull(payload.categoryCustom()));
        raw.put("face_exposure_plan", trimToNull(payload.faceExposurePlan()));
        raw.put("face_exposure_custom", trimToNull(payload.faceExposureCustom()));
        raw.put("target_duration_sec", payload.targetDurationSec());
        raw.put("shoot_planned", payload.shootPlanned());
        raw.put("shoot_environment", trimToNull(payload.shootEnvironment()));
        raw.put("core_material", trimToNull(payload.coreMaterial()));
        putReferenceTransferPayload(raw, payload);
        putSelectedCreationModePayload(raw, payload);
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
        putCategoryMetadata(normalized, category);
        normalized.put("category", category.canonicalName());
        normalized.put("intake_version_no", intakeVersionNo);
        normalized.put("required_fields_completed", missingFields.isEmpty());
        normalized.put("missing_fields", missingFields);
        normalized.put("raw_input_summary", buildRawInputSummary(payload));
        normalized.put("input_quality", buildInputQualityPayload(payload, missingFields));
        putReferenceTransferPayload(normalized, payload);
        putSelectedCreationModePayload(normalized, payload);
        normalized.put("fixed_inputs", buildFixedInputPayload(category, payload));
        return normalized;
    }

    private Map<String, Object> buildProductFactSheetPayload(
            ContentCategory category,
            SubmitIntakeRequest.IntakePayload payload
    ) {
        Map<String, Object> factSheet = new LinkedHashMap<>();
        List<String> missingFields = determineStrategicMissingFields(payload);
        putCategoryMetadata(factSheet, category);
        factSheet.put("category_custom", trimToNull(payload.categoryCustom()));
        factSheet.put("product_name", null);
        factSheet.put("product_url", null);
        factSheet.put("one_line_intro", trimToNull(payload.coreMaterial()));
        factSheet.put("core_problem", null);
        factSheet.put("core_benefits", List.of());
        factSheet.put("proof_points", List.of());
        factSheet.put("price_or_offer", null);
        factSheet.put("target_customer", null);
        factSheet.put("cta_goal", null);
        factSheet.put("face_exposure_plan", defaultIfBlank(payload.faceExposurePlan(), "optional"));
        factSheet.put("face_exposure_custom", trimToNull(payload.faceExposureCustom()));
        factSheet.put(
                "target_duration_sec",
                payload.targetDurationSec() != null ? payload.targetDurationSec() : DEFAULT_TARGET_DURATION_SEC
        );
        putDurationRangeMetadata(factSheet, inferDurationRange(payload.targetDurationSec()));
        factSheet.put("upload_platforms", List.of());
        factSheet.put("shoot_environment", trimToNull(payload.shootEnvironment()));
        factSheet.put("core_material", trimToNull(payload.coreMaterial()));
        putReferenceTransferPayload(factSheet, payload);
        putSelectedCreationModePayload(factSheet, payload);
        factSheet.put("must_include_phrases", List.of());
        factSheet.put("avoid_phrases", List.of());
        factSheet.put("strategic_gaps", missingFields);
        factSheet.put("input_quality", buildInputQualityPayload(payload, missingFields));
        return factSheet;
    }

    private List<String> determineStrategicMissingFields(SubmitIntakeRequest.IntakePayload payload) {
        List<String> missingFields = new ArrayList<>();
        if (trimToNull(payload.faceExposurePlan()) == null) {
            missingFields.add("face_exposure_plan");
        }
        if ("custom".equalsIgnoreCase(defaultIfBlank(payload.faceExposurePlan(), "")) && trimToNull(payload.faceExposureCustom()) == null) {
            missingFields.add("face_exposure_custom");
        }
        if (payload.targetDurationSec() == null) {
            missingFields.add("target_duration_sec");
        }
        if (Boolean.TRUE.equals(payload.shootPlanned()) && trimToNull(payload.shootEnvironment()) == null) {
            missingFields.add("shoot_environment");
        }
        if (trimToNull(payload.coreMaterial()) == null) {
            missingFields.add("core_material");
        }
        return missingFields;
    }

    private String buildRawInputSummary(SubmitIntakeRequest.IntakePayload payload) {
        List<String> parts = new java.util.ArrayList<>();
        if (trimToNull(payload.categoryCustom()) != null) {
            parts.add(payload.categoryCustom().trim());
        }
        if (trimToNull(payload.coreMaterial()) != null) {
            parts.add(payload.coreMaterial().trim());
        }
        if (trimToNull(payload.shootEnvironment()) != null) {
            parts.add(payload.shootEnvironment().trim());
        }
        return String.join(", ", parts);
    }

    private Map<String, Object> buildInputQualityPayload(
            SubmitIntakeRequest.IntakePayload payload,
            List<String> missingFields
    ) {
        boolean requiresFaceDetail = "custom".equalsIgnoreCase(defaultIfBlank(payload.faceExposurePlan(), ""));
        boolean requiresShootEnvironment = Boolean.TRUE.equals(payload.shootPlanned());
        int totalStrategicFields = 3 + (requiresFaceDetail ? 1 : 0) + 1 + (requiresShootEnvironment ? 1 : 0);
        int completedFields = totalStrategicFields - missingFields.size();
        List<String> defaultsUsed = new ArrayList<>();
        if (trimToNull(payload.faceExposurePlan()) == null) {
            defaultsUsed.add("face_exposure_plan");
        }
        if ("custom".equalsIgnoreCase(defaultIfBlank(payload.faceExposurePlan(), "")) && trimToNull(payload.faceExposureCustom()) == null) {
            defaultsUsed.add("face_exposure_custom");
        }
        if (payload.targetDurationSec() == null) {
            defaultsUsed.add("target_duration_sec");
        }
        if (Boolean.TRUE.equals(payload.shootPlanned()) && trimToNull(payload.shootEnvironment()) == null) {
            defaultsUsed.add("shoot_environment");
        }
        if (trimToNull(payload.coreMaterial()) == null) {
            defaultsUsed.add("core_material");
        }
        Map<String, Object> quality = new LinkedHashMap<>();
        quality.put("completeness_score", Math.round((completedFields / (double) totalStrategicFields) * 100.0) / 100.0);
        quality.put("has_face_plan", trimToNull(payload.faceExposurePlan()) != null);
        quality.put("has_face_plan_detail", !"custom".equalsIgnoreCase(defaultIfBlank(payload.faceExposurePlan(), ""))
                || trimToNull(payload.faceExposureCustom()) != null);
        quality.put("has_target_duration", payload.targetDurationSec() != null);
        quality.put("has_core_material", trimToNull(payload.coreMaterial()) != null);
        quality.put("has_shoot_environment", !Boolean.TRUE.equals(payload.shootPlanned()) || trimToNull(payload.shootEnvironment()) != null);
        quality.put("defaults_used", defaultsUsed);
        quality.put("followup_slots", missingFields);
        return quality;
    }

    private Map<String, Object> buildFixedInputPayload(
            ContentCategory category,
            SubmitIntakeRequest.IntakePayload payload
    ) {
        Map<String, Object> fixedInputs = new LinkedHashMap<>();
        putCategoryMetadata(fixedInputs, category);
        fixedInputs.put("category_custom", trimToNull(payload.categoryCustom()));
        fixedInputs.put("face_exposure_plan", trimToNull(payload.faceExposurePlan()));
        fixedInputs.put("face_exposure_custom", trimToNull(payload.faceExposureCustom()));
        fixedInputs.put("target_duration_sec", payload.targetDurationSec());
        putDurationRangeMetadata(fixedInputs, inferDurationRange(payload.targetDurationSec()));
        fixedInputs.put("shoot_planned", payload.shootPlanned());
        fixedInputs.put("core_material", trimToNull(payload.coreMaterial()));
        fixedInputs.put("shoot_environment", trimToNull(payload.shootEnvironment()));
        putReferenceTransferPayload(fixedInputs, payload);
        putSelectedCreationModePayload(fixedInputs, payload);
        return fixedInputs;
    }

    private void putReferenceTransferPayload(
            Map<String, Object> target,
            SubmitIntakeRequest.IntakePayload payload
    ) {
        target.put("reference_usage_mode", referenceUsageMode(payload).wireValue());
        target.put("reference_focus_point", trimToNull(payload.referenceFocusPoint()));
    }

    private ReferenceUsageMode referenceUsageMode(SubmitIntakeRequest.IntakePayload payload) {
        return ReferenceUsageMode.defaultIfNull(payload.referenceUsageMode());
    }

    private void putSelectedCreationModePayload(
            Map<String, Object> target,
            SubmitIntakeRequest.IntakePayload payload
    ) {
        SelectedCreationMode selectedCreationMode = payload.selectedCreationMode();
        if (selectedCreationMode == null) {
            return;
        }
        target.put("selectedCreationMode", selectedCreationMode.wireValue());
        target.put("selected_creation_mode", selectedCreationMode.wireValue());
        if (payload.referenceTemplatePreparationId() != null) {
            target.put("referenceTemplatePreparationId", payload.referenceTemplatePreparationId().toString());
            target.put("reference_template_preparation_id", payload.referenceTemplatePreparationId().toString());
        }
        Map<String, Object> referenceTemplatePayload = copyObjectMap(payload.referenceTemplatePayload());
        if (!referenceTemplatePayload.isEmpty()) {
            target.put("referenceTemplatePayload", referenceTemplatePayload);
            target.put("reference_template_payload", referenceTemplatePayload);
        }
    }

    private Map<String, Object> canonicalizeRawPayloadForDuplicate(Map<String, Object> rawPayload) {
        Map<String, Object> canonical = new LinkedHashMap<>(rawPayload);
        canonical.putIfAbsent("reference_usage_mode", ReferenceUsageMode.INSPIRATION_ONLY.wireValue());
        canonical.putIfAbsent("reference_focus_point", null);
        return canonical;
    }

    private DurationRange inferDurationRange(Integer targetDurationSec) {
        if (targetDurationSec == null) {
            return new DurationRange(null, DEFAULT_TARGET_DURATION_SEC, "기본 60초 이내", "default");
        }
        return switch (targetDurationSec) {
            case 15 -> new DurationRange(null, 15, "15초 이내", "preset");
            case 30 -> new DurationRange(15, 30, "15~30초", "preset");
            case 45 -> new DurationRange(30, 45, "30~45초", "preset");
            case 60 -> new DurationRange(45, 60, "45~60초", "preset");
            default -> new DurationRange(null, targetDurationSec, targetDurationSec + "초 이내", "custom");
        };
    }

    private void putDurationRangeMetadata(Map<String, Object> payload, DurationRange durationRange) {
        payload.put("target_duration_min_sec", durationRange.minSec());
        payload.put("target_duration_max_sec", durationRange.maxSec());
        payload.put("target_duration_range_label", durationRange.label());
        payload.put("target_duration_source", durationRange.source());
    }

    private record DurationRange(Integer minSec, int maxSec, String label, String source) {
    }

    private void putCategoryMetadata(Map<String, Object> payload, ContentCategory category) {
        payload.put("category", category.canonicalName());
        payload.put("frontendCategoryKey", category.frontendCategoryKey());
        payload.put("frontend_category_key", category.frontendCategoryKey());
        payload.put("categoryVariant", category.planningVariantKey());
        payload.put("category_variant", category.planningVariantKey());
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

    private Map<String, Object> copyObjectMap(Object rawValue) {
        Map<String, Object> normalized = new LinkedHashMap<>();
        if (!(rawValue instanceof Map<?, ?> source)) {
            return normalized;
        }
        for (Map.Entry<?, ?> entry : source.entrySet()) {
            if (entry.getKey() != null && entry.getValue() != null) {
                normalized.put(entry.getKey().toString(), entry.getValue());
            }
        }
        return normalized;
    }

    private String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String defaultIfBlank(String value, String defaultValue) {
        String normalized = trimToNull(value);
        return normalized != null ? normalized : defaultValue;
    }
}
