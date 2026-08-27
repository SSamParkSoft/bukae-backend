package com.java.bukae.project.workflow;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.UUID;

/** Deployment fence for the one-shot, target-only Reference recovery. */
@Getter
@Setter
@ConfigurationProperties(prefix = "app.temporal")
public class ReferenceRecoveryProperties {
    private boolean referenceRecoveryEnabled = false;
    private String referenceRecoveryReferenceAnalysisId = "";
    private String referenceRecoveryCreditEventId = "";
    private String referenceRecoveryPayloadSha256 = "";
    private int referenceRecoveryMaxAttempts = 1;
    private String namespace = "default";

    public boolean isDisabledTarget(UUID referenceAnalysisId) {
        return !referenceRecoveryEnabled
                && referenceAnalysisId != null
                && referenceAnalysisId.toString().equals(referenceRecoveryReferenceAnalysisId)
                && referenceRecoveryCreditEventId != null
                && !referenceRecoveryCreditEventId.isBlank();
    }
}
