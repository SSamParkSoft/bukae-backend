package com.java.bukae.project.workflow.reference;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Read-only evidence-profile adapter; it writes only allowlisted metadata. */
@Component
@Profile("reference-recovery-evidence")
public class ReferenceRecoveryEvidenceRunner {
    private final ReferenceTemporalHistoryRecoveryReader historyReader;
    private final ObjectMapper objectMapper;

    public ReferenceRecoveryEvidenceRunner(ReferenceTemporalHistoryRecoveryReader historyReader,
                                           ObjectMapper objectMapper) {
        this.historyReader = historyReader;
        this.objectMapper = objectMapper;
    }

    public void run(UUID referenceAnalysisId, UUID creditEventId, String payloadSha256, Path output) {
        if (referenceAnalysisId == null || creditEventId == null || payloadSha256 == null
                || !payloadSha256.matches("[A-Fa-f0-9]{64}") || output == null) {
            throw new IllegalArgumentException("exact recovery evidence arguments are required");
        }
        ReferenceRecoveryEvidence evidence = historyReader
                .read(referenceAnalysisId, creditEventId, payloadSha256)
                .orElseThrow(() -> new IllegalStateException("verified Temporal evidence is unavailable"));
        Map<String, Object> allowlisted = new LinkedHashMap<>();
        allowlisted.put("referenceAnalysisId", evidence.referenceAnalysisId());
        allowlisted.put("sourceId", evidence.sourceId());
        allowlisted.put("userId", evidence.userId());
        allowlisted.put("creditEventId", evidence.creditEventId());
        allowlisted.put("payloadSha256", evidence.payloadSha256());
        allowlisted.put("durationSec", evidence.durationSec());
        allowlisted.put("persistenceAckId", evidence.persistenceAckId());
        allowlisted.put("hasResultPayload", evidence.resultPayload() != null);
        try {
            Files.writeString(output, objectMapper.writeValueAsString(allowlisted));
        } catch (IOException failure) {
            throw new IllegalStateException("could not write recovery evidence", failure);
        }
    }
}
