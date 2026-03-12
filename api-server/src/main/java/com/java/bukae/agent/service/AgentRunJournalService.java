package com.java.bukae.agent.service;

import com.java.bukae.agent.entity.AgentNodeExecution;
import com.java.bukae.agent.entity.AgentRun;
import com.java.bukae.agent.repository.AgentNodeExecutionRepository;
import com.java.bukae.agent.repository.AgentRunRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AgentRunJournalService {

    private final AgentRunRepository agentRunRepository;
    private final AgentNodeExecutionRepository agentNodeExecutionRepository;

    @Transactional
    public void recordControlEvent(
            UUID jobId,
            String eventType,
            Long commandVersion,
            Long stateVersion,
            Map<String, Object> runMetadataPatch
    ) {
        String runIdValue = readString(runMetadataPatch, "run_id");
        if (runIdValue == null || runIdValue.isBlank()) {
            return;
        }

        UUID runId = UUID.fromString(runIdValue);
        AgentRun run = agentRunRepository.findById(runId)
                .orElseGet(() -> AgentRun.initialize(runId, jobId));

        String workflowVersion = readString(runMetadataPatch, "workflow_version");
        String planningMode = readString(runMetadataPatch, "planning_mode");
        String promptBundleVersion = readString(runMetadataPatch, "prompt_bundle_version");
        String modelRouteVersion = readString(runMetadataPatch, "model_route_version");
        String lastCheckpointStage = readString(runMetadataPatch, "last_checkpoint_stage");
        Integer leaseTtlSeconds = readInteger(runMetadataPatch, "lease_ttl_seconds");
        String terminalStatus = readTerminalStatus(eventType, runMetadataPatch);

        run.applyControlEvent(
                eventType,
                commandVersion,
                stateVersion,
                workflowVersion,
                promptBundleVersion,
                modelRouteVersion,
                planningMode,
                lastCheckpointStage,
                leaseTtlSeconds,
                terminalStatus
        );
        agentRunRepository.save(run);

        recordNodeExecution(jobId, runId, eventType, commandVersion, runMetadataPatch);
    }

    @Transactional(readOnly = true)
    public Optional<AgentRun> findLatestByJobId(UUID jobId) {
        return agentRunRepository.findTopByJobIdOrderByCreatedAtDesc(jobId);
    }

    @Transactional(readOnly = true)
    public java.util.List<AgentRun> findStaleRuns(LocalDateTime now) {
        return agentRunRepository.findByStatusInAndLeaseUntilBefore(
                java.util.List.of("RUNNING", "WAITING_USER_INPUT", "REVIEWING", "GENERATING"),
                now
        );
    }

    @Transactional
    public void markRecoveryRequested(UUID runId, long commandVersion, int leaseTtlSeconds) {
        agentRunRepository.findById(runId).ifPresent(run -> {
            run.markRecoveryRequested(commandVersion, leaseTtlSeconds);
            agentRunRepository.save(run);
        });
    }

    @Transactional
    public void deferLease(UUID runId, int leaseTtlSeconds) {
        agentRunRepository.findById(runId).ifPresent(run -> {
            run.deferLease(leaseTtlSeconds);
            agentRunRepository.save(run);
        });
    }

    @Transactional
    public void resumeLatestRun(UUID jobId, long commandVersion, long stateVersion, String workflowVersion, int leaseTtlSeconds) {
        agentRunRepository.findTopByJobIdOrderByCreatedAtDesc(jobId).ifPresent(run -> {
            run.resumeFromUserAnswer(commandVersion, stateVersion, workflowVersion, leaseTtlSeconds);
            agentRunRepository.save(run);
        });
    }

    @Transactional
    public void markRecoveryExhausted(UUID runId) {
        agentRunRepository.findById(runId).ifPresent(run -> {
            run.markRecoveryExhausted();
            agentRunRepository.save(run);
        });
    }

    @Transactional(readOnly = true)
    public Map<String, Object> buildNodeSummary(UUID runId) {
        Map<String, Object> summary = new HashMap<>();

        agentNodeExecutionRepository.findTopByRunIdOrderByCreatedAtDesc(runId)
                .ifPresent(latest -> summary.put("latest_node", toNodeSummary(latest)));

        agentNodeExecutionRepository.findTopByRunIdAndStatusOrderByCreatedAtDesc(runId, "failed")
                .ifPresent(lastFailed -> summary.put("last_failed_node", toNodeSummary(lastFailed)));

        List<AgentNodeExecution> executions = agentNodeExecutionRepository.findByRunId(runId);
        if (!executions.isEmpty()) {
            long completedCount = executions.stream().filter(execution -> "completed".equalsIgnoreCase(execution.getStatus())).count();
            long failedCount = executions.stream().filter(execution -> "failed".equalsIgnoreCase(execution.getStatus())).count();
            long startedCount = executions.stream().filter(execution -> "started".equalsIgnoreCase(execution.getStatus())).count();
            summary.put("node_counts", Map.of(
                    "total", executions.size(),
                    "completed", completedCount,
                    "failed", failedCount,
                    "started", startedCount
            ));
        }

        return summary;
    }

    private void recordNodeExecution(
            UUID jobId,
            UUID runId,
            String eventType,
            Long commandVersion,
            Map<String, Object> runMetadataPatch
    ) {
        String nodeName = readString(runMetadataPatch, "node_name");
        if (nodeName == null || commandVersion == null) {
            return;
        }

        int attempt = readInteger(runMetadataPatch, "attempt") != null ? readInteger(runMetadataPatch, "attempt") : 1;
        if ("NODE_STARTED".equalsIgnoreCase(eventType)) {
            AgentNodeExecution execution = agentNodeExecutionRepository
                    .findTopByRunIdAndCommandVersionAndNodeNameAndAttemptOrderByCreatedAtDesc(runId, commandVersion, nodeName, attempt)
                    .orElseGet(() -> AgentNodeExecution.start(
                            runId,
                            jobId,
                            commandVersion,
                            nodeName,
                            attempt,
                            readString(runMetadataPatch, "model_name"),
                            readString(runMetadataPatch, "prompt_version")
                    ));
            agentNodeExecutionRepository.save(execution);
            return;
        }

        if ("NODE_COMPLETED".equalsIgnoreCase(eventType) || "NODE_FAILED".equalsIgnoreCase(eventType)) {
            AgentNodeExecution execution = agentNodeExecutionRepository
                    .findTopByRunIdAndCommandVersionAndNodeNameAndAttemptOrderByCreatedAtDesc(runId, commandVersion, nodeName, attempt)
                    .orElseGet(() -> AgentNodeExecution.start(
                            runId,
                            jobId,
                            commandVersion,
                            nodeName,
                            attempt,
                            readString(runMetadataPatch, "model_name"),
                            readString(runMetadataPatch, "prompt_version")
                    ));
            execution.complete(
                    readString(runMetadataPatch, "node_status") != null ? readString(runMetadataPatch, "node_status") : eventType.toLowerCase(),
                    readInteger(runMetadataPatch, "latency_ms"),
                    readString(runMetadataPatch, "error_code"),
                    readString(runMetadataPatch, "model_name"),
                    readString(runMetadataPatch, "prompt_version")
            );
            agentNodeExecutionRepository.save(execution);
        }
    }

    private String readTerminalStatus(String eventType, Map<String, Object> runMetadataPatch) {
        if (!"RUN_RELEASED".equalsIgnoreCase(eventType) && !"NODE_FAILED".equalsIgnoreCase(eventType)) {
            return null;
        }

        String summary = readString(runMetadataPatch, "summary");
        if ("FAILED".equalsIgnoreCase(summary) || "COMPLETED".equalsIgnoreCase(summary)) {
            return summary.toUpperCase();
        }
        if ("NODE_FAILED".equalsIgnoreCase(eventType)) {
            return "FAILED";
        }
        return null;
    }

    private String readString(Map<String, Object> source, String key) {
        if (source == null) {
            return null;
        }
        Object rawValue = source.get(key);
        return rawValue != null ? rawValue.toString() : null;
    }

    private Integer readInteger(Map<String, Object> source, String key) {
        if (source == null) {
            return null;
        }
        Object rawValue = source.get(key);
        if (rawValue == null) {
            return null;
        }
        if (rawValue instanceof Number number) {
            return number.intValue();
        }
        return Integer.parseInt(rawValue.toString());
    }

    private Map<String, Object> toNodeSummary(AgentNodeExecution execution) {
        Map<String, Object> summary = new HashMap<>();
        summary.put("node_name", execution.getNodeName());
        summary.put("status", execution.getStatus());
        summary.put("attempt", execution.getAttempt());
        summary.put("command_version", execution.getCommandVersion());
        summary.put("model_name", execution.getModelName());
        summary.put("prompt_version", execution.getPromptVersion());
        summary.put("latency_ms", execution.getLatencyMs());
        summary.put("error_code", execution.getErrorCode());
        summary.put("started_at", execution.getStartedAt());
        summary.put("ended_at", execution.getEndedAt());
        return summary;
    }
}
