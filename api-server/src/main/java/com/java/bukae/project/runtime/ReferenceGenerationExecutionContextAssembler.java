package com.java.bukae.project.runtime;

import com.java.bukae.project.dto.internal.response.GenerationExecutionContextResponse;
import com.java.bukae.project.entity.BriefVersion;
import com.java.bukae.project.entity.GenerationRequest;
import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.entity.SelectedCreationMode;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Component
public class ReferenceGenerationExecutionContextAssembler {

    public GenerationExecutionContextResponse assemble(
            UUID projectId,
            UUID generationRequestId,
            GenerationRequest generationRequest,
            BriefVersion briefVersion,
            ReferenceAnalysis referenceAnalysis
    ) {
        Map<String, Object> envelope = objectMap(briefVersion.getProjectBrief().get("referenceTemplate"));
        Map<String, Object> payload = generationRequest.getReferenceTemplatePayload() != null
                ? new LinkedHashMap<>(generationRequest.getReferenceTemplatePayload())
                : envelope;
        return new GenerationExecutionContextResponse(
                projectId,
                generationRequestId,
                briefVersion.getBriefVersionId(),
                "single",
                1,
                SelectedCreationMode.REFERENCE_TEMPLATE.wireValue(),
                null,
                null,
                envelope,
                Map.of(),
                payload,
                "reference-template.v1",
                "template.route.v1",
                briefVersion.getProjectBrief(),
                briefVersion.getAdaptationRules() != null ? briefVersion.getAdaptationRules() : Map.of(),
                briefVersion.getRiskReport() != null ? briefVersion.getRiskReport() : Map.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of()
        );
    }

    private Map<String, Object> objectMap(Object value) {
        if (!(value instanceof Map<?, ?> raw)) return Map.of();
        Map<String, Object> result = new LinkedHashMap<>();
        raw.forEach((key, item) -> {
            if (key != null) result.put(key.toString(), item);
        });
        return result;
    }
}
