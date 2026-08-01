package com.java.bukae.project.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class ReferenceGuideTemplateAssembler {

    private static final String RESULT_SCHEMA = "reference-individual.v1";
    private static final String TEMPLATE_SCHEMA = "reference_template.v1";
    private static final int MAX_GENERATION_CONTEXT_BYTES = 12_000;

    private final ObjectMapper objectMapper;

    public ReferenceGuideTemplateAssembler(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public Map<String, Object> assemble(UUID referenceAnalysisId, Map<String, Object> resultPayload) {
        if (resultPayload == null || !RESULT_SCHEMA.equals(resultPayload.get("schemaVersion"))) {
            throw invalid("완료된 reference-individual.v1 결과가 필요합니다.");
        }
        UUID sourceId = uuid(resultPayload.get("sourceId"));
        if (sourceId == null) {
            Map<String, Object> source = objectMap(resultPayload.get("source"));
            sourceId = uuid(source.get("sourceId"));
        }
        if (referenceAnalysisId == null || sourceId == null) {
            throw invalid("reference 결과의 필수 UUID가 없습니다.");
        }

        List<String> summary3Lines = summaryLines(resultPayload.get("summary3Lines"));
        List<Map<String, Object>> timeline = timeline(resultPayload.get("timeline"), referenceAnalysisId);
        Map<String, Object> source = objectMap(resultPayload.get("source"));
        source.put("referenceAnalysisId", referenceAnalysisId.toString());
        source.put("sourceId", sourceId.toString());

        Map<String, Object> displayFramework = new LinkedHashMap<>();
        displayFramework.put("scenes", timeline);
        displayFramework.put("slots", List.of());
        displayFramework.put("sourceMappings", List.of());
        displayFramework.put("replacementDirectives", List.of());
        displayFramework.put("sceneAdaptationDrafts", List.of());
        displayFramework.put("adaptedScenes", List.of());
        displayFramework.put("fixedOverlayNote", "레퍼런스의 고정 오버레이는 원본을 그대로 복제하지 않고 촬영 시 참고용으로만 사용합니다.");

        Map<String, Object> generationContext = new LinkedHashMap<>();
        generationContext.put("referenceAnalysisId", referenceAnalysisId.toString());
        generationContext.put("sourceId", sourceId.toString());
        generationContext.put("source", source);
        generationContext.put("summary3Lines", summary3Lines);
        generationContext.put("timeline", timeline);
        generationContext.put("frameworkSteps", objectValue(resultPayload.get("frameworkSteps")));
        generationContext.put("style", objectValue(resultPayload.get("style")));
        generationContext.put("lenses", objectValue(resultPayload.get("lenses")));
        assertContextSize(generationContext);

        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("contractVersion", TEMPLATE_SCHEMA);
        envelope.put("referenceAnalysisId", referenceAnalysisId.toString());
        envelope.put("sourceId", sourceId.toString());
        envelope.put("displayFramework", displayFramework);
        envelope.put("generationContext", generationContext);
        return envelope;
    }

    private List<String> summaryLines(Object value) {
        if (!(value instanceof List<?> raw)) {
            throw invalid("reference 결과 summary3Lines가 필요합니다.");
        }
        List<String> lines = raw.stream()
                .map(item -> item == null ? "" : item.toString().trim())
                .filter(item -> !item.isBlank())
                .toList();
        if (lines.size() != 3) {
            throw invalid("reference 결과 summary3Lines는 정확히 3개의 nonblank line이어야 합니다.");
        }
        return List.copyOf(lines);
    }

    private List<Map<String, Object>> timeline(Object value, UUID referenceAnalysisId) {
        if (!(value instanceof List<?> raw) || raw.isEmpty()) {
            throw invalid("reference 결과 timeline이 비어 있습니다.");
        }
        List<Map<String, Object>> normalized = new ArrayList<>();
        double previousEnd = -1.0d;
        for (int index = 0; index < raw.size(); index++) {
            Map<String, Object> scene = objectMap(raw.get(index));
            double start = number(scene.get("startTimeSec"), scene.get("start_time_sec"));
            double end = number(scene.get("endTimeSec"), scene.get("end_time_sec"));
            if (start < 0 || end <= start || (index > 0 && start < previousEnd)) {
                throw invalid("reference 결과 timeline의 시간 범위가 올바르지 않습니다.");
            }
            previousEnd = end;
            Map<String, Object> normalizedScene = new LinkedHashMap<>(scene);
            normalizedScene.put("sceneId", UUID.nameUUIDFromBytes(
                    (referenceAnalysisId + ":scene:" + index).getBytes(StandardCharsets.UTF_8)).toString());
            normalizedScene.put("sceneNumber", index + 1);
            normalizedScene.put("startTimeSec", start);
            normalizedScene.put("endTimeSec", end);
            normalizedScene.put("transition", Map.of(
                    "type", "unknown",
                    "label", "전환 방식 판단 불가",
                    "evidence", "",
                    "confidence", 0.0d
            ));
            normalized.add(normalizedScene);
        }
        return List.copyOf(normalized);
    }

    private void assertContextSize(Map<String, Object> context) {
        try {
            if (objectMapper.writeValueAsString(context).getBytes(StandardCharsets.UTF_8).length > MAX_GENERATION_CONTEXT_BYTES) {
                throw invalid("reference generationContext가 12,000 bytes를 초과합니다.");
            }
        } catch (JsonProcessingException exception) {
            throw invalid("reference generationContext를 만들 수 없습니다.");
        }
    }

    private Map<String, Object> objectMap(Object value) {
        if (!(value instanceof Map<?, ?> raw)) {
            return new LinkedHashMap<>();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        raw.forEach((key, item) -> {
            if (key != null) result.put(key.toString(), item);
        });
        return result;
    }

    private Map<String, Object> objectValue(Object value) {
        return value instanceof Map<?, ?> ? objectMap(value) : Map.of();
    }

    private double number(Object primary, Object fallback) {
        Object value = primary != null ? primary : fallback;
        if (value instanceof Number number) return number.doubleValue();
        try {
            return Double.parseDouble(String.valueOf(value));
        } catch (RuntimeException exception) {
            return -1.0d;
        }
    }

    private UUID uuid(Object value) {
        if (value == null) return null;
        try {
            return UUID.fromString(String.valueOf(value));
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private BusinessException invalid(String message) {
        return new BusinessException(ErrorCode.INVALID_INPUT_VALUE, message);
    }
}
