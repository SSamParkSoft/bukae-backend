package com.java.bukae.project.runtime;

import com.java.bukae.project.dto.internal.response.PlanningExecutionContextResponse;
import com.java.bukae.project.entity.BenchmarkAnalysis;
import com.java.bukae.project.entity.BriefVersion;
import com.java.bukae.project.entity.GeneratedArtifact;
import com.java.bukae.project.entity.GeneratedArtifactType;
import com.java.bukae.project.entity.GenerationRequest;
import com.java.bukae.project.entity.IntakeSubmission;
import com.java.bukae.project.entity.PlanningMessage;
import com.java.bukae.project.entity.PlanningSession;
import com.java.bukae.project.entity.PlanningView;
import com.java.bukae.project.entity.ProductFactSheet;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ReferenceTemplatePreparation;
import com.java.bukae.project.repository.GeneratedArtifactRepository;
import com.java.bukae.project.repository.GenerationRequestRepository;
import com.java.bukae.project.repository.PlanningMessageRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class PlanningExecutionContextAssembler {

    private final PlanningMessageRepository planningMessageRepository;
    private final GenerationRequestRepository generationRequestRepository;
    private final GeneratedArtifactRepository generatedArtifactRepository;

    public PlanningExecutionContextResponse assemble(
            Project project,
            BenchmarkAnalysis benchmarkAnalysis,
            IntakeSubmission intakeSubmission,
            ProductFactSheet factSheet,
            PlanningView planningView,
            PlanningSession planningSession,
            BriefVersion latestBrief,
            ReferenceTemplatePreparation referenceTemplatePreparation
    ) {
        Map<String, Object> normalizedFormPayload = intakeSubmission.getNormalizedFormPayload() != null
                ? intakeSubmission.getNormalizedFormPayload()
                : Map.of();
        return new PlanningExecutionContextResponse(
                project.getProjectId(),
                project.getCategory() != null ? project.getCategory().canonicalName() : intakeSubmission.getCategory().canonicalName(),
                planningSession != null ? planningSession.getPlanningSessionId() : null,
                planningSession != null && hasText(planningSession.getPlanningMode()) ? planningSession.getPlanningMode() : "initial",
                project.getStatus().name(),
                project.getCurrentStep().name(),
                benchmarkAnalysis.getBenchmarkProfile() != null ? benchmarkAnalysis.getBenchmarkProfile() : Map.of(),
                benchmarkAnalysis.getBenchmarkDna() != null ? benchmarkAnalysis.getBenchmarkDna() : Map.of(),
                benchmarkAnalysis.getRiskReport() != null ? benchmarkAnalysis.getRiskReport() : Map.of(),
                benchmarkAnalysis.getAnalysisRawPayload() != null ? benchmarkAnalysis.getAnalysisRawPayload() : Map.of(),
                buildIntakeContext(intakeSubmission),
                factSheet.getFactSheetPayload() != null ? factSheet.getFactSheetPayload() : Map.of(),
                planningView != null && planningView.getCanonicalSlotState() != null ? planningView.getCanonicalSlotState() : Map.of(),
                planningView != null && planningView.getPlanningArtifacts() != null ? planningView.getPlanningArtifacts() : Map.of(),
                buildMessages(planningSession),
                buildLatestBriefPayload(latestBrief),
                buildLatestGenerationFeedback(project.getProjectId()),
                stringValue(normalizedFormPayload.get("selectedCreationMode"), stringValue(normalizedFormPayload.get("selected_creation_mode"), null)),
                referenceTemplatePreparation != null ? referenceTemplatePreparation.getPreparationId() : uuidValue(normalizedFormPayload.get("referenceTemplatePreparationId"), normalizedFormPayload.get("reference_template_preparation_id")),
                referenceTemplatePreparation != null && referenceTemplatePreparation.getResultPayload() != null
                        ? referenceTemplatePreparation.getResultPayload()
                        : Map.of(),
                objectMapValue(normalizedFormPayload.get("referenceTemplatePayload"), normalizedFormPayload.get("reference_template_payload"))
        );
    }

    private List<Map<String, Object>> buildMessages(PlanningSession planningSession) {
        if (planningSession == null) {
            return List.of();
        }
        return planningMessageRepository.findByPlanningSessionIdOrderByCreatedAtAsc(planningSession.getPlanningSessionId())
                .stream()
                .map(this::toPlanningMessagePayload)
                .toList();
    }

    private Map<String, Object> toPlanningMessagePayload(PlanningMessage message) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("role", message.getRole());
        item.put("message_type", message.getMessageType());
        item.put("content", message.getContent() != null ? message.getContent() : "");
        if (message.getPayload() != null && !message.getPayload().isEmpty()) {
            item.put("payload", message.getPayload());
        }
        return item;
    }

    private Map<String, Object> buildIntakeContext(IntakeSubmission intakeSubmission) {
        Map<String, Object> intakeContext = new LinkedHashMap<>();
        Map<String, Object> normalizedFormPayload = intakeSubmission.getNormalizedFormPayload() != null
                ? intakeSubmission.getNormalizedFormPayload()
                : Map.of();
        intakeContext.put("category", intakeSubmission.getCategory().canonicalName());
        intakeContext.put(
                "frontendCategoryKey",
                stringValue(normalizedFormPayload.get("frontendCategoryKey"), intakeSubmission.getCategory().frontendCategoryKey())
        );
        intakeContext.put(
                "categoryVariant",
                stringValue(normalizedFormPayload.get("categoryVariant"), intakeSubmission.getCategory().planningVariantKey())
        );
        intakeContext.put("intake_version_no", intakeSubmission.getVersionNo());
        intakeContext.put("required_fields_completed", normalizedFormPayload.getOrDefault("required_fields_completed", true));
        intakeContext.put("missing_fields", normalizedFormPayload.getOrDefault("missing_fields", List.of()));
        intakeContext.put("input_quality", normalizedFormPayload.getOrDefault("input_quality", Map.of()));
        intakeContext.put("raw_input_summary", stringValue(normalizedFormPayload.get("raw_input_summary"), ""));
        intakeContext.put("fixed_inputs", normalizedFormPayload.getOrDefault("fixed_inputs", Map.of()));
        intakeContext.put(
                "reference_usage_mode",
                stringValue(normalizedFormPayload.get("reference_usage_mode"), "inspiration_only")
        );
        intakeContext.put("reference_focus_point", trimToNull(stringValue(normalizedFormPayload.get("reference_focus_point"), null)));
        String selectedCreationMode = stringValue(
                normalizedFormPayload.get("selectedCreationMode"),
                stringValue(normalizedFormPayload.get("selected_creation_mode"), null)
        );
        if (hasText(selectedCreationMode)) {
            intakeContext.put("selectedCreationMode", selectedCreationMode);
            intakeContext.put("selected_creation_mode", selectedCreationMode);
        }
        return intakeContext;
    }

    private UUID uuidValue(Object primary, Object fallback) {
        String value = stringValue(primary, stringValue(fallback, null));
        if (!hasText(value)) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private Map<String, Object> objectMapValue(Object primary, Object fallback) {
        Object value = primary instanceof Map<?, ?> ? primary : fallback;
        if (!(value instanceof Map<?, ?> source)) {
            return Map.of();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : source.entrySet()) {
            if (entry.getKey() != null && entry.getValue() != null) {
                result.put(entry.getKey().toString(), entry.getValue());
            }
        }
        return result;
    }

    private Map<String, Object> buildLatestBriefPayload(BriefVersion latestBrief) {
        Map<String, Object> latestBriefPayload = new LinkedHashMap<>();
        if (latestBrief == null) {
            return latestBriefPayload;
        }
        latestBriefPayload.put("brief_version_id", latestBrief.getBriefVersionId());
        latestBriefPayload.put("status", latestBrief.getStatus().name());
        latestBriefPayload.put("title", latestBrief.getTitle());
        latestBriefPayload.put("project_brief", latestBrief.getProjectBrief() != null ? latestBrief.getProjectBrief() : Map.of());
        latestBriefPayload.put("adaptation_rules", latestBrief.getAdaptationRules() != null ? latestBrief.getAdaptationRules() : Map.of());
        latestBriefPayload.put("risk_report", latestBrief.getRiskReport() != null ? latestBrief.getRiskReport() : Map.of());
        latestBriefPayload.put("planning_summary", latestBrief.getPlanningSummary() != null ? latestBrief.getPlanningSummary() : "");
        return latestBriefPayload;
    }

    private Map<String, Object> buildLatestGenerationFeedback(UUID projectId) {
        GenerationRequest latestGenerationRequest = generationRequestRepository.findTopByProjectIdOrderByCreatedAtDesc(projectId)
                .orElse(null);
        if (latestGenerationRequest == null) {
            return Map.of();
        }

        Map<String, Object> feedback = new LinkedHashMap<>();
        feedback.put("generation_request_id", latestGenerationRequest.getGenerationRequestId());
        feedback.put("brief_version_id", latestGenerationRequest.getBriefVersionId());
        feedback.put("generation_status", latestGenerationRequest.getStatus().name());
        feedback.put("generation_mode", latestGenerationRequest.getGenerationMode());
        feedback.put("variant_count", latestGenerationRequest.getVariantCount());
        feedback.put("last_error_code", trimToNull(latestGenerationRequest.getLastErrorCode()));
        feedback.put("last_error_message", trimToNull(latestGenerationRequest.getLastErrorMessage()));

        List<GeneratedArtifact> artifacts = generatedArtifactRepository.findByGenerationRequestIdOrderByCreatedAtAsc(
                latestGenerationRequest.getGenerationRequestId()
        );
        Map<String, Object> guideContent = extractArtifactContentMap(artifacts, GeneratedArtifactType.GUIDE_JSON);
        if (!guideContent.isEmpty()) {
            Map<String, Object> generationQualityReview = toObjectMap(guideContent.get("generation_quality_review"));
            Map<String, Object> generationScorecard = toObjectMap(guideContent.get("generation_scorecard"));
            Map<String, Object> scriptPayload = toObjectMap(guideContent.get("script_payload"));
            Map<String, Object> variantBundle = toObjectMap(guideContent.get("variant_bundle"));
            feedback.put("generation_quality_review", generationQualityReview);
            feedback.put("generation_scorecard", generationScorecard);
            feedback.put("script_payload", scriptPayload);
            feedback.put("variant_bundle", variantBundle);
            feedback.put("comparison_summary", stringValue(variantBundle.get("comparison_summary"), ""));
            feedback.put("selected_variant_scorecard", toObjectMap(variantBundle.get("selected_variant_scorecard")));
            feedback.put("selected_variant_id", stringValue(variantBundle.get("selected_variant_id"), ""));
            feedback.put("selected_variant_summary", buildSelectedVariantSummary(variantBundle));
            feedback.put("variant_scorecard", buildVariantScorecard(variantBundle));
        }

        String scriptPreview = extractArtifactContentText(artifacts, GeneratedArtifactType.SCRIPT_MD);
        if (hasText(scriptPreview)) {
            feedback.put("script_preview", scriptPreview.substring(0, Math.min(scriptPreview.length(), 500)));
        }
        return feedback;
    }

    private Map<String, Object> buildSelectedVariantSummary(Map<String, Object> variantBundle) {
        String selectedVariantId = stringValue(variantBundle.get("selected_variant_id"), "");
        if (!hasText(selectedVariantId)) {
            return Map.of();
        }
        List<Map<String, Object>> variants = variantBundle.get("variants") instanceof List<?> list
                ? castListOfMaps(list)
                : List.of();
        for (Map<String, Object> variant : variants) {
            if (selectedVariantId.equals(stringValue(variant.get("variant_id"), ""))) {
                Map<String, Object> qualityReview = toObjectMap(variant.get("quality_review"));
                Map<String, Object> scorecard = toObjectMap(variant.get("scorecard"));
                Map<String, Object> summary = new LinkedHashMap<>();
                summary.put("variant_id", selectedVariantId);
                summary.put("title", stringValue(variant.get("title"), ""));
                summary.put("focus", stringValue(variant.get("focus"), ""));
                summary.put("overall_score", variant.get("overall_score"));
                summary.put("approved", booleanValue(qualityReview.get("approved")));
                summary.put("verdict", stringValue(qualityReview.get("verdict"), ""));
                summary.put("corrective_actions", stringListFromObject(qualityReview.get("corrective_actions")));
                summary.put("risk_flags", stringListFromObject(qualityReview.get("risk_flags")));
                if (!scorecard.isEmpty()) {
                    summary.put("strengths", scorecard.getOrDefault("strengths", List.of()));
                    summary.put("weaknesses", scorecard.getOrDefault("weaknesses", List.of()));
                    summary.put("traceability", toObjectMap(scorecard.get("traceability")));
                }
                return summary;
            }
        }
        return Map.of();
    }

    private List<Map<String, Object>> buildVariantScorecard(Map<String, Object> variantBundle) {
        Object rawVariants = variantBundle.get("variants");
        if (!(rawVariants instanceof List<?> rawList)) {
            return List.of();
        }
        return castListOfMaps(rawList).stream()
                .map(variant -> {
                    Map<String, Object> scorecard = toObjectMap(variant.get("scorecard"));
                    if (!scorecard.isEmpty()) {
                        return scorecard;
                    }
                    Map<String, Object> qualityReview = toObjectMap(variant.get("quality_review"));
                    Map<String, Object> fallbackScorecard = new LinkedHashMap<>();
                    fallbackScorecard.put("variant_id", stringValue(variant.get("variant_id"), ""));
                    fallbackScorecard.put("title", stringValue(variant.get("title"), ""));
                    fallbackScorecard.put("focus", stringValue(variant.get("focus"), ""));
                    fallbackScorecard.put("overall_score", variant.get("overall_score"));
                    fallbackScorecard.put("approved", booleanValue(qualityReview.get("approved")));
                    fallbackScorecard.put("verdict", stringValue(qualityReview.get("verdict"), ""));
                    fallbackScorecard.put("corrective_actions", stringListFromObject(qualityReview.get("corrective_actions")));
                    fallbackScorecard.put("risk_flags", stringListFromObject(qualityReview.get("risk_flags")));
                    return fallbackScorecard;
                })
                .toList();
    }

    private Map<String, Object> extractArtifactContentMap(List<GeneratedArtifact> artifacts, GeneratedArtifactType artifactType) {
        for (GeneratedArtifact artifact : artifacts) {
            if (artifact.getArtifactType() == artifactType && artifact.getMetadata() != null) {
                return toObjectMap(artifact.getMetadata().get("content"));
            }
        }
        return Map.of();
    }

    private String extractArtifactContentText(List<GeneratedArtifact> artifacts, GeneratedArtifactType artifactType) {
        for (GeneratedArtifact artifact : artifacts) {
            if (artifact.getArtifactType() == artifactType && artifact.getMetadata() != null) {
                Object content = artifact.getMetadata().get("content");
                if (content != null) {
                    return content.toString();
                }
            }
        }
        return "";
    }

    private List<Map<String, Object>> castListOfMaps(List<?> source) {
        return source.stream()
                .filter(Map.class::isInstance)
                .map(this::toObjectMap)
                .toList();
    }

    private List<String> stringListFromObject(Object payload) {
        if (!(payload instanceof List<?> source)) {
            return List.of();
        }
        return source.stream()
                .filter(item -> item != null && !item.toString().isBlank())
                .map(item -> item.toString().trim())
                .distinct()
                .toList();
    }

    private Map<String, Object> toObjectMap(Object payload) {
        if (!(payload instanceof Map<?, ?> source)) {
            return Map.of();
        }
        Map<String, Object> normalized = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : source.entrySet()) {
            if (entry.getKey() != null) {
                normalized.put(entry.getKey().toString(), entry.getValue());
            }
        }
        return normalized;
    }

    private boolean booleanValue(Object value) {
        if (value instanceof Boolean booleanValue) {
            return booleanValue;
        }
        return value != null && Boolean.parseBoolean(value.toString());
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private String trimToNull(String value) {
        return hasText(value) ? value.trim() : null;
    }

    private String stringValue(Object value, String fallback) {
        if (value == null) {
            return fallback;
        }
        String normalized = value.toString().trim();
        return normalized.isBlank() ? fallback : normalized;
    }
}
