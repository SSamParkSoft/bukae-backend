package com.java.bukae.agent.entity;

import com.java.bukae.common.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "agent_node_executions", indexes = {
        @Index(name = "idx_agent_node_executions_run_id", columnList = "runId"),
        @Index(name = "idx_agent_node_executions_job_id", columnList = "jobId")
})
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class AgentNodeExecution extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, columnDefinition = "uuid")
    private UUID runId;

    @Column(nullable = false, columnDefinition = "uuid")
    private UUID jobId;

    @Column(nullable = false)
    private long commandVersion;

    @Column(nullable = false, length = 100)
    private String nodeName;

    @Column(nullable = false)
    @Builder.Default
    private int attempt = 1;

    @Column(length = 100)
    private String modelName;

    @Column(length = 100)
    private String promptVersion;

    private Integer latencyMs;

    @Column(nullable = false, length = 50)
    private String status;

    @Column(length = 100)
    private String errorCode;

    private LocalDateTime startedAt;

    private LocalDateTime endedAt;

    public static AgentNodeExecution start(
            UUID runId,
            UUID jobId,
            long commandVersion,
            String nodeName,
            Integer attempt,
            String modelName,
            String promptVersion
    ) {
        return AgentNodeExecution.builder()
                .runId(runId)
                .jobId(jobId)
                .commandVersion(commandVersion)
                .nodeName(nodeName)
                .attempt(attempt != null ? attempt : 1)
                .modelName(modelName)
                .promptVersion(promptVersion)
                .status("started")
                .startedAt(LocalDateTime.now())
                .build();
    }

    public void complete(String status, Integer latencyMs, String errorCode, String modelName, String promptVersion) {
        this.status = status;
        this.latencyMs = latencyMs;
        this.errorCode = errorCode;
        if (modelName != null && !modelName.isBlank()) {
            this.modelName = modelName;
        }
        if (promptVersion != null && !promptVersion.isBlank()) {
            this.promptVersion = promptVersion;
        }
        if (this.startedAt == null) {
            this.startedAt = LocalDateTime.now();
        }
        this.endedAt = LocalDateTime.now();
    }
}
