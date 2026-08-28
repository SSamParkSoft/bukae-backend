package com.java.bukae.project.workflow.common;

import com.java.bukae.project.dto.response.CommonReferenceAnalysisResponse;
import com.java.bukae.project.entity.CommonReferenceAnalysisStatus;
import com.java.bukae.project.service.CommonReferenceAnalysisService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class CommonReferenceAnalysisTemporalActivitiesImpl implements CommonReferenceAnalysisTemporalActivities {
    private final CommonReferenceAnalysisService service;

    @Override
    public void markCommonReferenceAnalyzing(Map<String, Object> request) {
        service.markAnalyzing(uuid(request.get("userId")), uuid(request.get("commonAnalysisId")));
    }

    @Override
    public CommonReferenceAnalysisPersistenceAck persistCommonReferenceResult(Map<String, Object> request) {
        if (!CommonReferenceAnalysisTemporalContract.PERSISTENCE_VERSION.equals(request.get("schemaVersion"))
                || !com.java.bukae.project.entity.CommonReferenceAnalysis.CONTRACT_VERSION_V3.equals(request.get("contractVersion"))) {
            throw new IllegalArgumentException("invalid common contractVersion");
        }
        CommonReferenceAnalysisResponse response = service.persistResult(
                uuid(request.get("userId")), uuid(request.get("commonAnalysisId")), map(request.get("result")),
                listOfMaps(request.get("leaves")));
        boolean applied = response.status() == CommonReferenceAnalysisStatus.COMPLETED;
        return new CommonReferenceAnalysisPersistenceAck(
                CommonReferenceAnalysisTemporalContract.PERSISTENCE_ACK_VERSION,
                com.java.bukae.project.entity.CommonReferenceAnalysis.CONTRACT_VERSION_V3,
                response.commonAnalysisId(), applied ? "APPLIED" : "NOOP_TERMINAL", "NOT_APPLICABLE",
                applied ? UUID.randomUUID() : null, LocalDateTime.now(), applied ? null : response.status().name(), null);
    }

    @Override
    public CommonReferenceAnalysisFailureAck recordCommonReferenceFailure(Map<String, Object> request) {
        boolean expired = "EXPIRED".equals(String.valueOf(request.get("failure")));
        CommonReferenceAnalysisResponse response = service.recordFailure(
                uuid(request.get("userId")), uuid(request.get("commonAnalysisId")), String.valueOf(request.get("failure")));
        return new CommonReferenceAnalysisFailureAck(
                CommonReferenceAnalysisTemporalContract.FAILURE_ACK_VERSION,
                response.commonAnalysisId(), response.status().name(), "NOT_APPLICABLE", LocalDateTime.now(), null, null);
    }

    private UUID uuid(Object value) { return value instanceof UUID id ? id : UUID.fromString(String.valueOf(value)); }

    @SuppressWarnings("unchecked")
    private Map<String, Object> map(Object value) { return value instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of(); }

    @SuppressWarnings("unchecked")
    private java.util.List<Map<String, Object>> listOfMaps(Object value) {
        if (!(value instanceof java.util.List<?> values)) throw new IllegalArgumentException("invalid common leaves");
        return values.stream().map(this::map).toList();
    }
}
