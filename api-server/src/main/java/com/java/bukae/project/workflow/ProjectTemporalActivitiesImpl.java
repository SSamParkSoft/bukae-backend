package com.java.bukae.project.workflow;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.common.constants.MdcConstants;
import com.java.bukae.common.logging.MdcScope;
import com.java.bukae.project.dto.internal.request.BenchmarkAnalysisCompleteRequest;
import com.java.bukae.project.dto.internal.request.GenerationCompleteRequest;
import com.java.bukae.project.dto.internal.request.PlanningResultUpsertRequest;
import com.java.bukae.project.dto.internal.request.ProjectFailureRecordRequest;
import com.java.bukae.project.dto.internal.request.ReferenceTemplatePreparationCompleteRequest;
import com.java.bukae.project.runtime.ProjectRuntimeInternalService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Slf4j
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
        log.info("Temporal persistence activity 시작: fetchBenchmarkContext project_id={} request_keys={}", projectId, request.keySet());
        Map<String, Object> response = objectMapper.convertValue(
                projectRuntimeInternalService.getBenchmarkExecutionContext(projectId),
                MAP_TYPE
        );
        log.info(
                "Temporal persistence activity 완료: fetchBenchmarkContext project_id={} response_keys={} benchmark_submission_id={}",
                projectId,
                response.keySet(),
                response.get("benchmarkSubmissionId")
        );
        return response;
    }

    @Override
    public void persistBenchmarkAnalysis(Map<String, Object> request) {
        UUID projectId = parseUuid(request, "projectId");
        Map<String, Object> payload = nestedPayload(request);
        log.info(
                "Temporal persistence activity 시작: persistBenchmarkAnalysis project_id={} request_keys={} payload_keys={}",
                projectId,
                request.keySet(),
                payload.keySet()
        );
        BenchmarkAnalysisCompleteRequest convertedPayload = objectMapper.convertValue(
                payload,
                BenchmarkAnalysisCompleteRequest.class
        );
        projectRuntimeInternalService.completeBenchmarkAnalysis(projectId, convertedPayload);
        Map<String, Object> analysisRawPayload = copyMap(convertedPayload.analysisRawPayload());
        Map<String, Object> normalizedTabs = nestedMap(analysisRawPayload.get("normalized_analysis_tabs"));
        Map<String, Object> benchmarkBreakdown = nestedMap(analysisRawPayload.get("benchmark_breakdown"));
        Map<String, Object> frameBankSummary = nestedMap(analysisRawPayload.get("frame_bank_summary"));
        Map<String, Object> deepDiveAnalysis = nestedMap(analysisRawPayload.get("deep_dive_analysis"));
        Map<String, Object> evidenceSummary = nestedMap(analysisRawPayload.get("analysis_evidence_summary"));
        log.info(
                "Temporal persistence activity 완료: persistBenchmarkAnalysis project_id={} benchmark_submission_id={} analysis_version={} raw_keys={} normalized_tabs={} scene_count={} frame_bank_frames={} deep_dive_present={} deep_dive_sections={} evidence_keys={}",
                projectId,
                convertedPayload.benchmarkSubmissionId(),
                convertedPayload.analysisVersion(),
                analysisRawPayload.keySet(),
                normalizedTabs.keySet(),
                listSize(benchmarkBreakdown.get("scenes")),
                intValue(frameBankSummary.get("frame_count")),
                !deepDiveAnalysis.isEmpty(),
                deepDiveAnalysis.keySet(),
                evidenceSummary.keySet()
        );
    }

    @Override
    public void updateBenchmarkProgress(Map<String, Object> request) {
        UUID projectId = parseUuid(request, "projectId");
        UUID benchmarkSubmissionId = parseUuid(request, "benchmarkSubmissionId");
        Map<String, Object> progress = nestedMap(request.get("progress"));
        log.info(
                "Temporal persistence activity 시작: updateBenchmarkProgress project_id={} benchmark_submission_id={} stage={} percent={} request_keys={}",
                projectId,
                benchmarkSubmissionId,
                progress.get("stage"),
                progress.get("percent"),
                request.keySet()
        );
        projectRuntimeInternalService.updateBenchmarkProgress(projectId, benchmarkSubmissionId, progress);
        log.info(
                "Temporal persistence activity 완료: updateBenchmarkProgress project_id={} benchmark_submission_id={} stage={} percent={}",
                projectId,
                benchmarkSubmissionId,
                progress.get("stage"),
                progress.get("percent")
        );
    }

    @Override
    public Map<String, Object> fetchPlanningContext(Map<String, Object> request) {
        UUID projectId = parseUuid(request, "projectId");
        log.info("Temporal persistence activity 시작: fetchPlanningContext project_id={} request_keys={}", projectId, request.keySet());
        Map<String, Object> response = objectMapper.convertValue(
                projectRuntimeInternalService.getPlanningExecutionContext(projectId),
                MAP_TYPE
        );
        log.info(
                "Temporal persistence activity 완료: fetchPlanningContext project_id={} response_keys={} planning_session_id={}",
                projectId,
                response.keySet(),
                response.get("planningSessionId")
        );
        return response;
    }

    @Override
    public Map<String, Object> persistPlanningResult(Map<String, Object> request) {
        UUID projectId = parseUuid(request, "projectId");
        Map<String, Object> payload = nestedPayload(request);
        log.info(
                "Temporal persistence activity 시작: persistPlanningResult project_id={} request_keys={} payload_keys={}",
                projectId,
                request.keySet(),
                payload.keySet()
        );
        PlanningResultUpsertRequest convertedPayload = objectMapper.convertValue(
                payload,
                PlanningResultUpsertRequest.class
        );
        Map<String, Object> response = objectMapper.convertValue(
                projectRuntimeInternalService.upsertPlanningResult(projectId, convertedPayload),
                MAP_TYPE
        );
        log.info(
                "Temporal persistence activity 완료: persistPlanningResult project_id={} planning_session_id={} ready_for_approval={} planning_status={} applied={} ignored={} ignore_reason={}",
                projectId,
                convertedPayload.planningSessionId(),
                convertedPayload.readyForApproval(),
                convertedPayload.planningStatus(),
                response.get("applied"),
                response.get("ignored"),
                response.get("ignoreReason")
        );
        return response;
    }

    @Override
    public Map<String, Object> fetchGenerationContext(Map<String, Object> request) {
        UUID projectId = parseUuid(request, "projectId");
        UUID generationRequestId = parseUuid(request, "generationRequestId");
        log.info(
                "Temporal persistence activity 시작: fetchGenerationContext project_id={} generation_request_id={} request_keys={}",
                projectId,
                generationRequestId,
                request.keySet()
        );
        Map<String, Object> response = objectMapper.convertValue(
                projectRuntimeInternalService.getGenerationExecutionContext(projectId, generationRequestId),
                MAP_TYPE
        );
        log.info(
                "Temporal persistence activity 완료: fetchGenerationContext project_id={} generation_request_id={} response_keys={} brief_version_id={}",
                projectId,
                generationRequestId,
                response.keySet(),
                response.get("briefVersionId")
        );
        return response;
    }

    @Override
    public void persistGenerationResult(Map<String, Object> request) {
        UUID projectId = parseUuid(request, "projectId");
        UUID generationRequestId = parseUuid(request, "generationRequestId");
        Map<String, Object> payload = nestedPayload(request);
        log.info(
                "Temporal persistence activity 시작: persistGenerationResult project_id={} generation_request_id={} request_keys={} payload_keys={}",
                projectId,
                generationRequestId,
                request.keySet(),
                payload.keySet()
        );
        GenerationCompleteRequest convertedPayload = objectMapper.convertValue(
                payload,
                GenerationCompleteRequest.class
        );
        projectRuntimeInternalService.completeGeneration(projectId, generationRequestId, convertedPayload);
        log.info(
                "Temporal persistence activity 완료: persistGenerationResult project_id={} generation_request_id={} guide_keys={} script_length={}",
                projectId,
                generationRequestId,
                convertedPayload.guideContent() != null ? convertedPayload.guideContent().keySet() : java.util.Set.of(),
                convertedPayload.scriptContent() != null ? convertedPayload.scriptContent().length() : 0
        );
    }

    @Override
    public Map<String, Object> fetchReferenceTemplatePreparationContext(Map<String, Object> request) {
        UUID projectId = parseUuid(request, "projectId");
        UUID preparationId = parseUuid(request, "preparationId");
        log.info(
                "Temporal persistence activity 시작: fetchReferenceTemplatePreparationContext project_id={} preparation_id={} request_keys={}",
                projectId,
                preparationId,
                request.keySet()
        );
        Map<String, Object> response = objectMapper.convertValue(
                projectRuntimeInternalService.getReferenceTemplatePreparationExecutionContext(projectId, preparationId),
                MAP_TYPE
        );
        log.info(
                "Temporal persistence activity 완료: fetchReferenceTemplatePreparationContext project_id={} preparation_id={} response_keys={}",
                projectId,
                preparationId,
                response.keySet()
        );
        return response;
    }

    @Override
    public void persistReferenceTemplatePreparationResult(Map<String, Object> request) {
        UUID projectId = parseUuid(request, "projectId");
        UUID preparationId = parseUuid(request, "preparationId");
        Map<String, Object> payload = nestedPayload(request);
        log.info(
                "Temporal persistence activity 시작: persistReferenceTemplatePreparationResult project_id={} preparation_id={} request_keys={} payload_keys={}",
                projectId,
                preparationId,
                request.keySet(),
                payload.keySet()
        );
        ReferenceTemplatePreparationCompleteRequest convertedPayload = objectMapper.convertValue(
                payload,
                ReferenceTemplatePreparationCompleteRequest.class
        );
        projectRuntimeInternalService.completeReferenceTemplatePreparation(projectId, preparationId, convertedPayload);
        log.info(
                "Temporal persistence activity 완료: persistReferenceTemplatePreparationResult project_id={} preparation_id={}",
                projectId,
                preparationId
        );
    }

    @Override
    public Map<String, Object> recordProjectFailure(Map<String, Object> request) {
        UUID projectId = parseUuid(request, "projectId");
        try (MdcScope ignored = MdcScope.putAll(Map.of(
                MdcConstants.PROJECT_ID, projectId,
                MdcConstants.OPERATION, "recordProjectFailure"
        ))) {
            Map<String, Object> payload = nestedPayload(request);
            log.info(
                    "Temporal persistence activity 시작: recordProjectFailure project_id={} request_keys={} payload_keys={}",
                    projectId,
                    request.keySet(),
                    payload.keySet()
            );
            ProjectFailureRecordRequest convertedPayload = objectMapper.convertValue(
                    payload,
                    ProjectFailureRecordRequest.class
            );
            try (MdcScope failureScope = MdcScope.put(MdcConstants.FAILURE_CATEGORY, convertedPayload.failureCategory())) {
                Map<String, Object> response = objectMapper.convertValue(
                        projectRuntimeInternalService.recordProjectFailure(projectId, convertedPayload),
                        MAP_TYPE
                );
                log.info(
                        "Temporal persistence activity 완료: recordProjectFailure project_id={} source={} category={} retryable={} status={} credit_status={}",
                        projectId,
                        convertedPayload.source(),
                        convertedPayload.failureCategory(),
                        convertedPayload.retryable(),
                        response.get("status"),
                        response.get("creditStatus")
                );
                return response;
            }
        }
    }

    private UUID parseUuid(Map<String, Object> request, String key) {
        Object raw = request.get(key);
        if (raw == null) {
            throw new IllegalArgumentException("Missing required key: " + key);
        }
        return UUID.fromString(raw.toString());
    }

    private Map<String, Object> nestedPayload(Map<String, Object> request) {
        Map<String, Object> payload = copyMap(request);
        // Temporal serializes activity arguments as an envelope.  Depending on
        // the worker/client version, persistence payloads can be wrapped more
        // than once (for example {projectId, payload: {payload: {...}}}).
        // Keep unwrapping only the known envelope key and cap the depth so an
        // arbitrary user payload cannot cause an unbounded walk.
        for (int depth = 0; depth < 3; depth++) {
            Object nested = payload.get("payload");
            if (!(nested instanceof Map<?, ?> nestedMap)) {
                break;
            }
            payload = copyMap(nestedMap);
        }
        return payload;
    }

    private Map<String, Object> copyMap(Map<?, ?> source) {
        if (source == null) {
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

    private Map<String, Object> nestedMap(Object raw) {
        if (raw instanceof Map<?, ?> mapValue) {
            return copyMap(mapValue);
        }
        return Map.of();
    }

    private int listSize(Object raw) {
        if (raw instanceof java.util.Collection<?> collection) {
            return collection.size();
        }
        return 0;
    }

    private int intValue(Object raw) {
        if (raw instanceof Number number) {
            return number.intValue();
        }
        if (raw != null) {
            try {
                return Integer.parseInt(raw.toString());
            } catch (NumberFormatException ignored) {
                return 0;
            }
        }
        return 0;
    }
}
