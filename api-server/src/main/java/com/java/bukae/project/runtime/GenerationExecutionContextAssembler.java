package com.java.bukae.project.runtime;

import com.java.bukae.project.dto.internal.response.GenerationExecutionContextResponse;
import com.java.bukae.project.entity.BenchmarkAnalysis;
import com.java.bukae.project.entity.BriefVersion;
import com.java.bukae.project.entity.GenerationRequest;
import com.java.bukae.project.entity.PlanningView;
import com.java.bukae.project.entity.ProductFactSheet;
import com.java.bukae.project.entity.ReferenceTemplatePreparation;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;

@Component
public class GenerationExecutionContextAssembler {

    public GenerationExecutionContextResponse assemble(
            UUID projectId,
            UUID generationRequestId,
            GenerationRequest generationRequest,
            BriefVersion briefVersion,
            BenchmarkAnalysis benchmarkAnalysis,
            ProductFactSheet factSheet,
            PlanningView planningView,
            ReferenceTemplatePreparation referenceTemplatePreparation
    ) {
        return new GenerationExecutionContextResponse(
                projectId,
                generationRequestId,
                briefVersion.getBriefVersionId(),
                generationRequest.getGenerationMode(),
                generationRequest.getVariantCount(),
                com.java.bukae.project.entity.SelectedCreationMode
                        .defaultIfNull(generationRequest.getSelectedCreationMode())
                        .wireValue(),
                generationRequest.getBenchmarkAnalysisId(),
                generationRequest.getReferenceTemplatePreparationId(),
                referenceTemplateFromBrief(briefVersion),
                referenceTemplatePreparation != null && referenceTemplatePreparation.getResultPayload() != null
                        ? referenceTemplatePreparation.getResultPayload()
                        : Map.of(),
                directBenchmarkAuditMetadata(generationRequest) ? Map.of()
                        : generationRequest.getReferenceTemplatePayload() != null
                        ? generationRequest.getReferenceTemplatePayload()
                        : Map.of(),
                generationRequest.getPromptBundleVersion(),
                generationRequest.getModelRouteVersion(),
                briefVersion.getProjectBrief() != null ? briefVersion.getProjectBrief() : Map.of(),
                briefVersion.getAdaptationRules() != null ? briefVersion.getAdaptationRules() : Map.of(),
                briefVersion.getRiskReport() != null ? briefVersion.getRiskReport() : Map.of(),
                planningView != null && planningView.getCanonicalSlotState() != null ? planningView.getCanonicalSlotState() : Map.of(),
                benchmarkAnalysis.getBenchmarkProfile() != null ? benchmarkAnalysis.getBenchmarkProfile() : Map.of(),
                benchmarkAnalysis.getBenchmarkDna() != null ? benchmarkAnalysis.getBenchmarkDna() : Map.of(),
                benchmarkAnalysis.getAnalysisRawPayload() != null ? benchmarkAnalysis.getAnalysisRawPayload() : Map.of(),
                factSheet.getFactSheetPayload() != null ? factSheet.getFactSheetPayload() : Map.of()
        );
    }

    private Map<String, Object> referenceTemplateFromBrief(BriefVersion briefVersion) {
        if (briefVersion.getProjectBrief() == null) {
            return Map.of();
        }
        Object value = briefVersion.getProjectBrief().get("referenceTemplate");
        return value instanceof Map<?, ?> raw ? copyObjectMap(raw) : Map.of();
    }

    private Map<String, Object> copyObjectMap(Map<?, ?> raw) {
        Map<String, Object> result = new java.util.LinkedHashMap<>();
        raw.forEach((key, value) -> {
            if (key != null) {
                result.put(key.toString(), value);
            }
        });
        return result;
    }

    private boolean directBenchmarkAuditMetadata(GenerationRequest generationRequest) {
        return "DIRECT_BENCHMARK_V1".equals(generationRequest.getGenerationMode())
                && generationRequest.getReferenceTemplatePayload() != null
                && generationRequest.getReferenceTemplatePayload().containsKey("directIdempotencyKey");
    }
}
