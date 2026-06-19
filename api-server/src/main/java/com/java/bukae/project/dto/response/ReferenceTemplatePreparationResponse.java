package com.java.bukae.project.dto.response;

import com.java.bukae.project.entity.ReferenceTemplatePreparation;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Schema(description = "레퍼런스 템플릿 준비 상태/결과")
public record ReferenceTemplatePreparationResponse(
        UUID preparationId,
        String status,
        UUID projectId,
        UUID benchmarkAnalysisId,
        Map<String, Object> displayFramework,
        List<Map<String, Object>> slots,
        List<Map<String, Object>> sourceMappings,
        List<Map<String, Object>> replacementDirectives,
        List<Map<String, Object>> sceneAdaptationDrafts,
        List<Map<String, Object>> adaptedScenes,
        Map<String, Object> fixedOverlayNote,
        Map<String, Object> generationContext,
        String lastErrorCode,
        String lastErrorMessage,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
    public static ReferenceTemplatePreparationResponse from(ReferenceTemplatePreparation preparation) {
        Map<String, Object> resultPayload = preparation.getResultPayload() != null
                ? preparation.getResultPayload()
                : Map.of();
        return new ReferenceTemplatePreparationResponse(
                preparation.getPreparationId(),
                preparation.getStatus().name(),
                preparation.getProjectId(),
                preparation.getBenchmarkAnalysisId(),
                objectMap(resultPayload.get("displayFramework")),
                objectList(resultPayload.get("slots")),
                objectList(resultPayload.get("sourceMappings")),
                objectList(resultPayload.get("replacementDirectives")),
                objectList(resultPayload.get("sceneAdaptationDrafts")),
                objectList(resultPayload.get("adaptedScenes")),
                objectMap(resultPayload.get("fixedOverlayNote")),
                objectMap(resultPayload.get("generationContext")),
                preparation.getLastErrorCode(),
                preparation.getLastErrorMessage(),
                preparation.getCreatedAt(),
                preparation.getUpdatedAt()
        );
    }

    private static Map<String, Object> objectMap(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> normalized = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (entry.getKey() != null) {
                    normalized.put(entry.getKey().toString(), entry.getValue());
                }
            }
            return normalized;
        }
        return Map.of();
    }

    private static List<Map<String, Object>> objectList(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        return list.stream()
                .filter(Map.class::isInstance)
                .map(ReferenceTemplatePreparationResponse::objectMap)
                .toList();
    }
}
