package com.java.bukae.project.workflow;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Getter
@Setter
@ConfigurationProperties(prefix = "app.temporal")
public class TemporalWorkflowProperties {

    private boolean enabled = false;
    private String target = "127.0.0.1:7233";
    private String namespace = "default";
    private String projectTaskQueue = "project-lifecycle";
    private String projectPersistenceTaskQueue = "project-persistence";
    private String projectWorkflowIdPrefix = "project";
    private String referenceIntelligenceLifecycleTaskQueue = "reference-intelligence-lifecycle";
    private String referenceIntelligencePersistenceTaskQueue = "reference-intelligence-persistence";
    private long workerStartRetryDelayMs = 5000L;

    public String buildProjectWorkflowId(String projectId) {
        return projectWorkflowIdPrefix + "-" + projectId;
    }
}
