package com.java.bukae.project.workflow.common;

import com.java.bukae.project.dto.response.CommonReferenceAnalysisResponse;
import com.java.bukae.project.entity.CommonReferenceAnalysisStatus;
import com.java.bukae.project.service.CommonReferenceAnalysisService;
import com.java.bukae.project.ideation.ReferenceIdeationService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class CommonReferenceAnalysisTemporalActivitiesImpl
        implements CommonReferenceAnalysisTemporalActivities, ReferenceIdeationTemporalActivities {
    private final CommonReferenceAnalysisService service;
    private final ReferenceIdeationService ideationService;

    @Override
    public void markCommonReferenceAnalyzing(Map<String, Object> request) {
        service.markAnalyzing(uuid(request.get("userId")), uuid(request.get("commonAnalysisId")));
    }

    @Override
    public CommonReferenceAnalysisPersistenceAck persistReferenceIdeationResult(Map<String, Object> request) {
        if (!CommonReferenceAnalysisTemporalContract.PERSISTENCE_VERSION.equals(request.get("schemaVersion"))
                || !com.java.bukae.project.entity.CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1.equals(request.get("contractVersion"))) {
            throw new IllegalArgumentException("invalid reference ideation contractVersion");
        }
        CommonReferenceAnalysisResponse response = ideationService.persistIdeationResult(
                uuid(request.get("userId")), uuid(request.get("commonAnalysisId")), map(request.get("result")),
                text(request.get("workflowId")), text(request.get("runId")), text(request.get("requestHash")));
        boolean applied = response.status() == CommonReferenceAnalysisStatus.COMPLETED;
        return new CommonReferenceAnalysisPersistenceAck(
                CommonReferenceAnalysisTemporalContract.PERSISTENCE_ACK_VERSION,
                com.java.bukae.project.entity.CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1,
                response.commonAnalysisId(), applied ? "APPLIED" : "NOOP_TERMINAL", "NOT_APPLICABLE",
                applied ? UUID.randomUUID() : null, LocalDateTime.now(), applied ? null : response.status().name(), null);
    }

    @Override
    public CommonReferenceAnalysisFailureAck recordReferenceIdeationFailure(Map<String, Object> request) {
        if (!CommonReferenceAnalysisTemporalContract.FAILURE_ACK_VERSION.equals(request.get("schemaVersion"))
                || !com.java.bukae.project.entity.CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1.equals(request.get("contractVersion"))) {
            throw new IllegalArgumentException("invalid reference ideation failure contractVersion");
        }
        CommonReferenceAnalysisResponse response = ideationService.recordIdeationFailure(
                uuid(request.get("userId")), uuid(request.get("commonAnalysisId")),
                text(request.get("failure")), text(request.get("workflowId")), text(request.get("runId")),
                text(request.get("requestHash")));
        return new CommonReferenceAnalysisFailureAck(
                CommonReferenceAnalysisTemporalContract.FAILURE_ACK_VERSION,
                response.commonAnalysisId(), response.status().name(), "NOT_APPLICABLE", LocalDateTime.now(), null, null);
    }

    private UUID uuid(Object value) { return value instanceof UUID id ? id : UUID.fromString(String.valueOf(value)); }

    private String text(Object value) { return value == null ? null : String.valueOf(value); }

    @SuppressWarnings("unchecked")
    private Map<String, Object> map(Object value) { return value instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of(); }

}
