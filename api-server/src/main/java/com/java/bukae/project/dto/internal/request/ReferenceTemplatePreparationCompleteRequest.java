package com.java.bukae.project.dto.internal.request;

import java.util.List;
import java.util.Map;

public record ReferenceTemplatePreparationCompleteRequest(
        Map<String, Object> displayFramework,
        List<Map<String, Object>> slots,
        List<Map<String, Object>> sourceMappings,
        List<Map<String, Object>> replacementDirectives,
        List<Map<String, Object>> sceneAdaptationDrafts,
        List<Map<String, Object>> adaptedScenes,
        Map<String, Object> fixedOverlayNote,
        Map<String, Object> generationContext
) {
}
