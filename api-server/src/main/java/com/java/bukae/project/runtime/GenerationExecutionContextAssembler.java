package com.java.bukae.project.runtime;

import com.java.bukae.project.dto.internal.response.GenerationExecutionContextResponse;
import com.java.bukae.project.entity.BenchmarkAnalysis;
import com.java.bukae.project.entity.BriefVersion;
import com.java.bukae.project.entity.GenerationRequest;
import com.java.bukae.project.entity.PlanningView;
import com.java.bukae.project.entity.ProductFactSheet;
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
            PlanningView planningView
    ) {
        return new GenerationExecutionContextResponse(
                projectId,
                generationRequestId,
                briefVersion.getBriefVersionId(),
                generationRequest.getGenerationMode(),
                generationRequest.getVariantCount(),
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
}
