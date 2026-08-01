package com.java.bukae.project.workflow.reference;

import com.java.bukae.project.dto.response.ReferenceAnalysisResponse;
import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import com.java.bukae.project.entity.ReferenceFailure;
import com.java.bukae.project.service.ReferenceIntelligenceService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class ReferenceAnalysisTemporalActivitiesImpl implements ReferenceAnalysisTemporalActivities {

    private final ReferenceIntelligenceService referenceIntelligenceService;

    @Override
    public void markReferenceAnalysisMetadataPending(Map<String, Object> request) {
        referenceIntelligenceService.markMetadataPending(
                uuid(request, "userId"), uuid(request, "referenceAnalysisId"));
    }

    @Override
    public ReferenceAnalysisAuthorizationAck authorizeReferenceAnalysis(Map<String, Object> request) {
        UUID userId = uuid(request, "userId");
        UUID referenceAnalysisId = uuid(request, "referenceAnalysisId");
        UUID sourceId = uuid(request, "sourceId");
        Map<String, Object> metadata = map(request.get("metadata"));
        double durationSec = number(metadata.get("durationSec"));
        List<Map<String, Object>> timecodes = maps(request.get("timecodes"));
        ReferenceAnalysisResponse response = referenceIntelligenceService.authorizeAfterMetadata(
                userId, referenceAnalysisId, durationSec, timecodes);
        boolean terminal = response.status() == ReferenceAnalysisStatus.FAILED
                || response.status() == ReferenceAnalysisStatus.EXPIRED
                || response.status() == ReferenceAnalysisStatus.COMPLETED;
        String status = terminal ? "TERMINAL" : "AUTHORIZED";
        String creditStatus = terminal ? "ABSENT" : "RESERVED";
        return new ReferenceAnalysisAuthorizationAck(
                ReferenceIntelligenceTemporalContract.AUTHORIZATION_ACK_VERSION,
                referenceAnalysisId,
                sourceId,
                status,
                creditStatus,
                LocalDateTime.now(),
                null
        );
    }

    @Override
    public ReferenceAnalysisPersistenceAck persistReferenceAnalysisResult(Map<String, Object> request) {
        UUID userId = uuid(request, "userId");
        UUID referenceAnalysisId = uuid(request, "referenceAnalysisId");
        UUID sourceId = uuid(request, "sourceId");
        UUID persistenceAckId = request.get("persistenceAckId") == null
                ? UUID.randomUUID() : uuid(request, "persistenceAckId");
        Map<String, Object> result = map(request.get("result"));
        String thumbnailStorageKey = result.get("thumbnailStorageKey") == null
                ? null : String.valueOf(result.get("thumbnailStorageKey"));
        ReferenceAnalysisResponse response = thumbnailStorageKey == null
                ? referenceIntelligenceService.persistIndividualResult(
                        userId, referenceAnalysisId, result, maps(request.get("timecodes")), persistenceAckId)
                : referenceIntelligenceService.persistIndividualResult(
                        userId, referenceAnalysisId, result, maps(request.get("timecodes")), persistenceAckId,
                        thumbnailStorageKey);
        String status = response.status() == ReferenceAnalysisStatus.COMPLETED ? "APPLIED" : "TERMINAL";
        String creditStatus = response.status() == ReferenceAnalysisStatus.COMPLETED
                ? "COMMITTED" : "ALREADY_SETTLED";
        return new ReferenceAnalysisPersistenceAck(
                ReferenceIntelligenceTemporalContract.PERSIST_ANALYSIS_ACK_VERSION,
                referenceAnalysisId,
                sourceId,
                status,
                response.status().name(),
                creditStatus,
                response.status() == ReferenceAnalysisStatus.COMPLETED ? persistenceAckId : null,
                LocalDateTime.now(),
                null
        );
    }

    @Override
    public ReferenceAnalysisFailureAck recordReferenceAnalysisFailure(Map<String, Object> request) {
        UUID userId = uuid(request, "userId");
        UUID referenceAnalysisId = uuid(request, "referenceAnalysisId");
        UUID sourceId = uuid(request, "sourceId");
        ReferenceFailure failure = parseFailure(request.get("failure"));
        ReferenceAnalysisResponse response = referenceIntelligenceService.recordFailure(
                userId, referenceAnalysisId, failure);
        String resultStatus = response.status() == ReferenceAnalysisStatus.EXPIRED ? "EXPIRED" : "FAILED";
        return new ReferenceAnalysisFailureAck(
                ReferenceIntelligenceTemporalContract.FAILURE_ACK_VERSION,
                referenceAnalysisId,
                sourceId,
                response.status() == ReferenceAnalysisStatus.FAILED || response.status() == ReferenceAnalysisStatus.EXPIRED
                        ? "APPLIED" : "TERMINAL",
                resultStatus,
                "RELEASED",
                LocalDateTime.now(),
                null
        );
    }

    private ReferenceFailure parseFailure(Object raw) {
        if (raw instanceof ReferenceFailure failure) {
            return failure;
        }
        try {
            return ReferenceFailure.valueOf(String.valueOf(raw));
        } catch (RuntimeException ignored) {
            return ReferenceFailure.INTERNAL;
        }
    }

    private UUID uuid(Map<String, Object> request, String key) {
        Object raw = request.get(key);
        if (raw == null) {
            throw new IllegalArgumentException("Missing required key: " + key);
        }
        return raw instanceof UUID value ? value : UUID.fromString(raw.toString());
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> map(Object raw) {
        return raw instanceof Map<?, ?> value ? (Map<String, Object>) value : Map.of();
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> maps(Object raw) {
        return raw instanceof List<?> value ? (List<Map<String, Object>>) value : List.of();
    }

    private double number(Object raw) {
        return raw instanceof Number value ? value.doubleValue() : Double.NaN;
    }
}
