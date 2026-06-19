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
    public Map<String, Object> toResultPayload() {
        return Map.of(
                "displayFramework", displayFramework != null ? displayFramework : Map.of(),
                "slots", slots != null ? slots : List.of(),
                "sourceMappings", sourceMappings != null ? sourceMappings : List.of(),
                "replacementDirectives", replacementDirectives != null ? replacementDirectives : List.of(),
                "sceneAdaptationDrafts", sceneAdaptationDrafts != null ? sceneAdaptationDrafts : List.of(),
                "adaptedScenes", adaptedScenes != null ? adaptedScenes : List.of(),
                "fixedOverlayNote", fixedOverlayNote != null ? fixedOverlayNote : Map.of(),
                "generationContext", generationContext != null ? generationContext : Map.of()
        );
    }
}
