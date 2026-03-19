package com.java.bukae.project.workflow;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.project.dto.internal.request.BenchmarkAnalysisCompleteRequest;
import com.java.bukae.project.dto.internal.request.GenerationCompleteRequest;
import com.java.bukae.project.dto.internal.request.PlanningResultUpsertRequest;
import com.java.bukae.project.runtime.ProjectRuntimeInternalService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class ProjectTemporalActivitiesImpl implements ProjectTemporalActivities {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private final ProjectRuntimeInternalService projectRuntimeInternalService;
    private final ObjectMapper objectMapper;

    @Override
    public Map<String, Object> fetchBenchmarkContext(Map<String, Object> request) {
        UUID projectId = parseUuid(request, "projectId");
        return objectMapper.convertValue(
                projectRuntimeInternalService.getBenchmarkExecutionContext(projectId),
                MAP_TYPE
        );
    }

    @Override
    public void persistBenchmarkAnalysis(Map<String, Object> request) {
        UUID projectId = parseUuid(request, "projectId");
        Map<String, Object> payload = nestedPayload(request);
        BenchmarkAnalysisCompleteRequest convertedPayload = objectMapper.convertValue(
                payload,
                BenchmarkAnalysisCompleteRequest.class
        );
        projectRuntimeInternalService.completeBenchmarkAnalysis(projectId, convertedPayload);
    }

    @Override
    public Map<String, Object> fetchPlanningContext(Map<String, Object> request) {
        UUID projectId = parseUuid(request, "projectId");
        return objectMapper.convertValue(
                projectRuntimeInternalService.getPlanningExecutionContext(projectId),
                MAP_TYPE
        );
    }

    @Override
    public void persistPlanningResult(Map<String, Object> request) {
        UUID projectId = parseUuid(request, "projectId");
        Map<String, Object> payload = nestedPayload(request);
        PlanningResultUpsertRequest convertedPayload = objectMapper.convertValue(
                payload,
                PlanningResultUpsertRequest.class
        );
        projectRuntimeInternalService.upsertPlanningResult(projectId, convertedPayload);
    }

    @Override
    public Map<String, Object> fetchGenerationContext(Map<String, Object> request) {
        UUID projectId = parseUuid(request, "projectId");
        UUID generationRequestId = parseUuid(request, "generationRequestId");
        return objectMapper.convertValue(
                projectRuntimeInternalService.getGenerationExecutionContext(projectId, generationRequestId),
                MAP_TYPE
        );
    }

    @Override
    public void persistGenerationResult(Map<String, Object> request) {
        UUID projectId = parseUuid(request, "projectId");
        UUID generationRequestId = parseUuid(request, "generationRequestId");
        Map<String, Object> payload = nestedPayload(request);
        GenerationCompleteRequest convertedPayload = objectMapper.convertValue(
                payload,
                GenerationCompleteRequest.class
        );
        projectRuntimeInternalService.completeGeneration(projectId, generationRequestId, convertedPayload);
    }

    private UUID parseUuid(Map<String, Object> request, String key) {
        Object raw = request.get(key);
        if (raw == null) {
            throw new IllegalArgumentException("Missing required key: " + key);
        }
        return UUID.fromString(raw.toString());
    }

    private Map<String, Object> nestedPayload(Map<String, Object> request) {
        Object payload = request.get("payload");
        if (payload instanceof Map<?, ?> payloadMap) {
            return copyMap(payloadMap);
        }
        return copyMap(request);
    }

    private Map<String, Object> copyMap(Map<?, ?> source) {
        Map<String, Object> normalized = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : source.entrySet()) {
            if (entry.getKey() != null) {
                normalized.put(entry.getKey().toString(), entry.getValue());
            }
        }
        return normalized;
    }
}
