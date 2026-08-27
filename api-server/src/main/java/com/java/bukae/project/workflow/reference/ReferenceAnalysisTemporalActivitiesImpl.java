package com.java.bukae.project.workflow.reference;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.dto.response.ReferenceAnalysisResponse;
import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import com.java.bukae.project.entity.ReferenceFailure;
import com.java.bukae.project.service.ReferenceIntelligenceService;
import com.java.bukae.project.service.ReferenceDurationContractException;
import com.java.bukae.project.workflow.ReferenceRecoveryProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Component
public class ReferenceAnalysisTemporalActivitiesImpl implements ReferenceAnalysisTemporalActivities {

    private final ReferenceIntelligenceService referenceIntelligenceService;
    private final ReferenceRecoveryProperties recoveryProperties;

    public ReferenceAnalysisTemporalActivitiesImpl(ReferenceIntelligenceService referenceIntelligenceService) {
        this(referenceIntelligenceService, new ReferenceRecoveryProperties());
    }

    @Autowired
    public ReferenceAnalysisTemporalActivitiesImpl(ReferenceIntelligenceService referenceIntelligenceService,
                                                   ReferenceRecoveryProperties recoveryProperties) {
        this.referenceIntelligenceService = referenceIntelligenceService;
        this.recoveryProperties = recoveryProperties;
    }

    @Override
    public void markReferenceAnalysisMetadataPending(Map<String, Object> request) {
        requireVersion(request, ReferenceIntelligenceTemporalContract.METADATA_PAYLOAD_VERSION);
        referenceIntelligenceService.markMetadataPending(
                uuid(request, "userId"), uuid(request, "referenceAnalysisId"));
    }

    @Override
    public ReferenceAnalysisAuthorizationAck authorizeReferenceAnalysis(Map<String, Object> request) {
        requireVersion(request, ReferenceIntelligenceTemporalContract.AUTHORIZATION_PAYLOAD_VERSION);
        UUID userId = uuid(request, "userId");
        UUID referenceAnalysisId = uuid(request, "referenceAnalysisId");
        UUID sourceId = uuid(request, "sourceId");
        requireStage(request, "AUTHORIZATION");
        Map<String, Object> metadata = map(request.get("metadata"));
        List<Map<String, Object>> timecodes = maps(request.get("timecodes"));
        ReferenceAnalysisResponse response;
        try {
            BigDecimal durationSec = com.java.bukae.project.service.ReferenceDurationCanonicalizer
                    .validateCanonical(metadata.get("durationSec"));
            response = referenceIntelligenceService.authorizeAfterMetadata(
                    userId, referenceAnalysisId, durationSec, timecodes);
        } catch (ReferenceDurationContractException exception) {
            response = referenceIntelligenceService.recordFailureOutcome(
                    userId, referenceAnalysisId, ReferenceFailure.DURATION_CONTRACT_INVALID).response();
        }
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
        requireVersion(request, ReferenceIntelligenceTemporalContract.PERSIST_ANALYSIS_PAYLOAD_VERSION);
        requireContractVersion(request, com.java.bukae.project.entity.ReferenceAnalysis.CONTRACT_VERSION_V3);
        requireStage(request, "PERSISTENCE");
        UUID userId = uuid(request, "userId");
        UUID referenceAnalysisId = uuid(request, "referenceAnalysisId");
        UUID sourceId = uuid(request, "sourceId");
        if (recoveryProperties.isDisabledTarget(referenceAnalysisId)) {
            return new ReferenceAnalysisPersistenceAck(
                    ReferenceIntelligenceTemporalContract.PERSIST_ANALYSIS_ACK_VERSION,
                    com.java.bukae.project.entity.ReferenceAnalysis.CONTRACT_VERSION_V3,
                    referenceAnalysisId,
                    sourceId,
                    "DEFERRED",
                    "RECOVERY_DEFERRED",
                    "RESERVED",
                    null,
                    LocalDateTime.now(),
                    null);
        }
        UUID persistenceAckId = request.get("persistenceAckId") == null
                ? UUID.randomUUID() : uuid(request, "persistenceAckId");
        ReferenceIntelligenceService.ReferencePersistenceOutcome outcome;
        try {
            ActivityResultPayload payload = unwrapActivityResult(
                    map(request.get("result")), referenceAnalysisId, sourceId,
                    com.java.bukae.project.entity.ReferenceAnalysis.CONTRACT_VERSION_V3);
            outcome = referenceIntelligenceService.persistIndividualResultOutcome(
                    userId,
                    referenceAnalysisId,
                    payload.result(),
                    maps(request.get("timecodes")),
                    persistenceAckId,
                    payload.thumbnailStorageKey());
        } catch (ReferenceDurationContractException exception) {
            ReferenceIntelligenceService.ReferenceFailureOutcome failure =
                    referenceIntelligenceService.recordFailureOutcome(
                            userId, referenceAnalysisId, ReferenceFailure.DURATION_CONTRACT_INVALID);
            return new ReferenceAnalysisPersistenceAck(
                    ReferenceIntelligenceTemporalContract.PERSIST_ANALYSIS_ACK_VERSION,
                    com.java.bukae.project.entity.ReferenceAnalysis.CONTRACT_VERSION_V3,
                    referenceAnalysisId,
                    sourceId,
                    "TERMINAL",
                    failure.response().status().name(),
                    failure.creditStatus(),
                    null,
                    LocalDateTime.now(),
                    ReferenceDurationContractException.PUBLIC_CODE);
        } catch (BusinessException exception) {
            if (exception.getErrorCode() == ErrorCode.PAYMENT_STATE_CONFLICT) {
                return new ReferenceAnalysisPersistenceAck(
                        ReferenceIntelligenceTemporalContract.PERSIST_ANALYSIS_ACK_VERSION,
                        com.java.bukae.project.entity.ReferenceAnalysis.CONTRACT_VERSION_V3,
                        referenceAnalysisId,
                        sourceId,
                        "TERMINAL",
                        "PAYMENT_STATE_CONFLICT",
                        "REVIEW_REQUIRED",
                        null,
                        LocalDateTime.now(),
                        ErrorCode.PAYMENT_STATE_CONFLICT.getCode());
            }
            ReferenceIntelligenceService.ReferenceFailureOutcome failure =
                    referenceIntelligenceService.recordFailureOutcome(
                            userId, referenceAnalysisId, ReferenceFailure.ANALYSIS_FAILED);
            return new ReferenceAnalysisPersistenceAck(
                    ReferenceIntelligenceTemporalContract.PERSIST_ANALYSIS_ACK_VERSION,
                    com.java.bukae.project.entity.ReferenceAnalysis.CONTRACT_VERSION_V3,
                    referenceAnalysisId,
                    sourceId,
                    "TERMINAL",
                    failure.response().status().name(),
                    failure.creditStatus(),
                    null,
                    LocalDateTime.now(),
                    null);
        }
        String status = outcome.response().status() == ReferenceAnalysisStatus.COMPLETED ? "APPLIED" : "TERMINAL";
        return new ReferenceAnalysisPersistenceAck(
                ReferenceIntelligenceTemporalContract.PERSIST_ANALYSIS_ACK_VERSION,
                com.java.bukae.project.entity.ReferenceAnalysis.CONTRACT_VERSION_V3,
                referenceAnalysisId,
                sourceId,
                status,
                outcome.response().status().name(),
                outcome.creditStatus(),
                outcome.response().status() == ReferenceAnalysisStatus.COMPLETED ? persistenceAckId : null,
                LocalDateTime.now(),
                null
        );
    }

    @Override
    public ReferenceAnalysisFailureAck recordReferenceAnalysisFailure(Map<String, Object> request) {
        requireVersion(request, ReferenceIntelligenceTemporalContract.FAILURE_PAYLOAD_VERSION);
        UUID userId = uuid(request, "userId");
        UUID referenceAnalysisId = uuid(request, "referenceAnalysisId");
        UUID sourceId = uuid(request, "sourceId");
        requireStage(request, "GEMINI", "MATERIALIZATION", "VALIDATION", "INTERNAL");
        if (!(request.get("attempt") instanceof Number attempt) || attempt.intValue() < 1) {
            throw new IllegalArgumentException("Backend Temporal attempt is required");
        }
        Map<String, Object> failure = map(request.get("failure"));
        ReferenceFailure parsedFailure = parseFailure(failure.get("code"));
        ReferenceIntelligenceService.ReferenceFailureOutcome outcome =
                referenceIntelligenceService.recordFailureOutcome(userId, referenceAnalysisId, parsedFailure);
        String resultStatus = outcome.response().status() == ReferenceAnalysisStatus.EXPIRED ? "EXPIRED" : "FAILED";
        return new ReferenceAnalysisFailureAck(
                ReferenceIntelligenceTemporalContract.FAILURE_ACK_VERSION,
                referenceAnalysisId,
                sourceId,
                outcome.response().status() == ReferenceAnalysisStatus.FAILED
                                || outcome.response().status() == ReferenceAnalysisStatus.EXPIRED
                        ? "APPLIED" : "TERMINAL",
                resultStatus,
                outcome.creditStatus(),
                LocalDateTime.now(),
                null
        );
    }

    private ActivityResultPayload unwrapActivityResult(
            Map<String, Object> wrapper,
            UUID expectedReferenceAnalysisId,
            UUID expectedSourceId,
            String expectedContractVersion
    ) {
        requireVersion(wrapper, ReferenceIntelligenceTemporalContract.ACTIVITY_RESULT_VERSION);
        requireKeys(wrapper, Set.of(
                "schemaVersion", "contractVersion", "referenceAnalysisId", "sourceId", "workflowId", "runId",
                "applicationAttempt", "durationSec", "result", "privateThumbnail"));
        if (!expectedReferenceAnalysisId.equals(uuid(wrapper, "referenceAnalysisId"))
                || !expectedSourceId.equals(uuid(wrapper, "sourceId"))
                || !expectedContractVersion.equals(wrapper.get("contractVersion"))
                || !StringUtils.hasText(string(wrapper.get("workflowId")))
                || !StringUtils.hasText(string(wrapper.get("runId")))) {
            throw new IllegalArgumentException("activity result identity is invalid");
        }
        Object applicationAttempt = wrapper.get("applicationAttempt");
        if (!(applicationAttempt instanceof Number number)
                || (number.intValue() != 1 && number.intValue() != 2)) {
            throw new IllegalArgumentException("applicationAttempt must be 1 or 2");
        }
        BigDecimal durationSec = com.java.bukae.project.service.ReferenceDurationCanonicalizer
                .validateCanonical(wrapper.get("durationSec"));
        Map<String, Object> result = map(wrapper.get("result"));
        Map<String, Object> thumbnail = map(wrapper.get("privateThumbnail"));
        requireVersion(thumbnail, "reference-analysis-thumbnail.v1");
        requireKeys(thumbnail, Set.of("schemaVersion", "thumbnailStorageKey"));
        if (!thumbnail.containsKey("thumbnailStorageKey")) {
            throw new IllegalArgumentException("thumbnailStorageKey is required");
        }
        Object rawKey = thumbnail.get("thumbnailStorageKey");
        if (rawKey != null && !(rawKey instanceof String)) {
            throw new IllegalArgumentException("thumbnailStorageKey must be null or string");
        }
        return new ActivityResultPayload(result, (String) rawKey, durationSec);
    }

    private ReferenceFailure parseFailure(Object raw) {
        return switch (String.valueOf(raw)) {
            case "PROVIDER_RATE_LIMITED" -> ReferenceFailure.PROVIDER_RATE_LIMITED;
            case "SOURCE_UNAVAILABLE" -> ReferenceFailure.SOURCE_UNAVAILABLE;
            case "DURATION_CONTRACT_INVALID", "REFERENCE_DURATION_CONTRACT_INVALID" ->
                    ReferenceFailure.DURATION_CONTRACT_INVALID;
            case "INTERNAL" -> ReferenceFailure.INTERNAL;
            default -> ReferenceFailure.INTERNAL;
        };
    }

    private void requireStage(Map<String, Object> request, String... allowed) {
        String stage = string(request.get("stage"));
        for (String candidate : allowed) {
            if (candidate.equals(stage)) {
                return;
            }
        }
        throw new IllegalArgumentException("invalid reference activity stage");
    }

    private void requireVersion(Map<String, Object> request, String expected) {
        if (!expected.equals(request.get("schemaVersion"))) {
            throw new IllegalArgumentException("schemaVersion must be " + expected);
        }
    }

    private void requireContractVersion(Map<String, Object> request, String expected) {
        if (!expected.equals(request.get("contractVersion"))) {
            throw new IllegalArgumentException("contractVersion must be " + expected);
        }
    }

    private void requireKeys(Map<String, Object> request, Set<String> expected) {
        if (!request.keySet().equals(expected)) {
            throw new IllegalArgumentException("payload keys are not exact");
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
        if (!(raw instanceof Map<?, ?> value)) {
            throw new IllegalArgumentException("Map payload is required");
        }
        return (Map<String, Object>) value;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> maps(Object raw) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> value)) {
            throw new IllegalArgumentException("List payload is required");
        }
        return (List<Map<String, Object>>) value;
    }

    private String string(Object raw) {
        return raw instanceof String value ? value : "";
    }

    private BigDecimal decimal(Object raw) {
        return com.java.bukae.project.service.ReferenceDurationCanonicalizer.decimal(raw);
    }

    private record ActivityResultPayload(
            Map<String, Object> result,
            String thumbnailStorageKey,
            BigDecimal durationSec
    ) {
    }
}
