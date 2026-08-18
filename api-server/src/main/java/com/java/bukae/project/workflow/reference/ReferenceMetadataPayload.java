package com.java.bukae.project.workflow.reference;

import java.util.UUID;
import java.math.BigDecimal;

public record ReferenceMetadataPayload(
        String schemaVersion,
        UUID referenceAnalysisId,
        UUID sourceId,
        String sourceUrl,
        String platform,
        String platformVideoId,
        BigDecimal durationSec
) {
    public ReferenceMetadataPayload {
        if (!ReferenceIntelligenceTemporalContract.METADATA_PAYLOAD_VERSION.equals(schemaVersion)) {
            throw new IllegalArgumentException("schemaVersion must be reference-metadata.v1");
        }
    }
}
