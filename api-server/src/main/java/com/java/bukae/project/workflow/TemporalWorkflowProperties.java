package com.java.bukae.project.workflow;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Getter
@Setter
@ConfigurationProperties(prefix = "app.temporal")
public class TemporalWorkflowProperties {

    private boolean enabled = false;
    private String target = "";
    private boolean dispatchEnabled = false;
    private boolean referenceV2Enabled = false;
    private boolean referenceRecoveryEnabled = false;
    private String referenceRecoveryReferenceAnalysisId = "";
    private String referenceRecoveryCreditEventId = "";
    private String referenceRecoveryPayloadSha256 = "";
    private int referenceRecoveryMaxAttempts = 1;
    private String namespace = "default";
    private String projectTaskQueue = "project-lifecycle";
    private String projectPersistenceTaskQueue = "project-persistence";
    private String projectWorkflowIdPrefix = "project";
    private String referenceIntelligenceLifecycleTaskQueue = "reference-intelligence-lifecycle";
    private String referenceIntelligencePersistenceTaskQueue = "reference-intelligence-persistence";
    private String referenceIntelligenceAnalysisTaskQueue = "reference-intelligence-analysis";
    private long workerStartRetryDelayMs = 5000L;

    public String buildProjectWorkflowId(String projectId) {
        return projectWorkflowIdPrefix + "-" + projectId;
    }
}
