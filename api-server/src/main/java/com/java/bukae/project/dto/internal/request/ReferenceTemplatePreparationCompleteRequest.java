package com.java.bukae.project.dto.internal.request;

import java.util.Map;

public record ReferenceTemplatePreparationCompleteRequest(
        Map<String, Object> displayFramework,
        java.util.List<Map<String, Object>> slots,
        java.util.List<Map<String, Object>> sourceMappings,
        Map<String, Object> generationContext
) {
    public Map<String, Object> toResultPayload() {
        return Map.of(
                "displayFramework", displayFramework != null ? displayFramework : Map.of(),
                "slots", slots != null ? slots : java.util.List.of(),
                "sourceMappings", sourceMappings != null ? sourceMappings : java.util.List.of(),
                "generationContext", generationContext != null ? generationContext : Map.of()
        );
    }
}
