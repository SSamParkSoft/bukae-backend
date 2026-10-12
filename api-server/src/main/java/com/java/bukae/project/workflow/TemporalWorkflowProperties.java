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
    private String namespace = "default";
    private String projectWorkflowIdPrefix = "project";
    private String referenceIntelligenceLifecycleTaskQueue = "reference-intelligence-lifecycle";
    private String referenceIntelligencePersistenceTaskQueue = "reference-intelligence-persistence";
    private String referenceIntelligenceAnalysisTaskQueue = "reference-intelligence-analysis";
    private int persistenceMaxConcurrentActivities = 16;
    private long workerStartRetryDelayMs = 5000L;

    public String buildProjectWorkflowId(String projectId) {
        return projectWorkflowIdPrefix + "-" + projectId;
    }
}
