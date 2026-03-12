package com.java.bukae.agent.dto.response;

import com.java.bukae.agent.entity.AgentJob;
import com.java.bukae.agent.entity.AgentRun;
import com.java.bukae.agent.entity.AgentWorkflowState;
import com.java.bukae.agent.entity.JobStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "에이전트 파이프라인 생성 결과 응답 DTO")
public class AgentJobResponse {

    @Schema(description = "부여된 고유 작업 ID (UUID 형식, SSE 구독 시 사용)", example = "123e4567-e89b-12d3-a456-426614174000")
    private UUID jobId;

    @Schema(description = "현재 작업 상태 (초기 생성 시 항상 PENDING)", example = "PENDING")
    private JobStatus status;

    @Schema(description = "작업 생성 시각")
    private LocalDateTime createdAt;

    @Schema(description = "작업 내 통합 결과물 데이터 맵 (가이드, 스크립트 등 URL 모음)")
    private Map<String, Object> resultData;

    @Schema(description = "현재 실행(run) 요약")
    private Map<String, Object> runSummary;

    @Schema(description = "가장 최근 리뷰 결과")
    private Map<String, Object> latestReview;

    @Schema(description = "현재 fact graph 요약")
    private Map<String, Object> factGraphSummary;

    @Schema(description = "벤치마킹 상세 분석이 포함된 skeleton URL")
    private String benchmarkBreakdownUrl;

    public static AgentJobResponse fromEntity(AgentJob job) {
        return fromEntity(job, null);
    }

    public static AgentJobResponse fromEntity(AgentJob job, AgentWorkflowState workflowState) {
        return fromEntity(job, workflowState, null);
    }

    public static AgentJobResponse fromEntity(
            AgentJob job,
            AgentWorkflowState workflowState,
            AgentRun agentRun
    ) {
        Map<String, Object> resultData = job.getResultData();
        Map<String, Object> snapshotData = workflowState != null ? workflowState.getSnapshotData() : null;
        return AgentJobResponse.builder()
                .jobId(job.getId())
                .status(job.getStatus())
                .createdAt(job.getCreatedAt())
                .resultData(resultData)
                .runSummary(extractRunSummary(snapshotData, agentRun))
                .latestReview(extractLatestReview(snapshotData))
                .factGraphSummary(extractMap(snapshotData, "factGraph"))
                .benchmarkBreakdownUrl(extractBenchmarkBreakdownUrl(resultData, snapshotData))
                .build();
    }

    private static Map<String, Object> extractRunSummary(Map<String, Object> snapshotData, AgentRun agentRun) {
        Map<String, Object> runSummary = extractMap(snapshotData, "runMetadata");
        if (agentRun == null) {
            return runSummary;
        }

        Map<String, Object> merged = runSummary != null ? new HashMap<>(runSummary) : new HashMap<>();
        merged.put("run_id", agentRun.getRunId().toString());
        merged.put("job_id", agentRun.getJobId().toString());
        merged.put("state_version", agentRun.getStateVersion());
        merged.put("command_version", agentRun.getActiveCommandVersion());
        merged.put("workflow_version", agentRun.getWorkflowVersion());
        merged.put("planning_mode", agentRun.getPlanningMode());
        merged.put("status", agentRun.getStatus());
        merged.put("terminal_status", agentRun.getTerminalStatus());
        merged.put("last_heartbeat_at", agentRun.getLastHeartbeatAt());
        merged.put("last_checkpoint_stage", agentRun.getLastCheckpointStage());
        merged.put("lease_until", agentRun.getLeaseUntil());
        merged.put("recovery_attempts", agentRun.getRecoveryAttempts());
        merged.put("prompt_bundle_version", agentRun.getPromptBundleVersion());
        merged.put("model_route_version", agentRun.getModelRouteVersion());
        return merged;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> extractMap(Map<String, Object> snapshotData, String key) {
        if (snapshotData == null) {
            return null;
        }
        Object rawValue = snapshotData.get(key);
        if (rawValue instanceof Map<?, ?> rawMap) {
            return new HashMap<>((Map<String, Object>) rawMap);
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> extractLatestReview(Map<String, Object> snapshotData) {
        if (snapshotData == null) {
            return null;
        }
        Object rawReports = snapshotData.get("reviewReports");
        if (rawReports instanceof List<?> reports && !reports.isEmpty()) {
            Object lastReport = reports.get(reports.size() - 1);
            if (lastReport instanceof Map<?, ?> rawMap) {
                return new HashMap<>((Map<String, Object>) rawMap);
            }
        }

        Object rawFinalOutputReview = snapshotData.get("finalOutputReview");
        if (rawFinalOutputReview instanceof Map<?, ?> rawMap) {
            return new HashMap<>((Map<String, Object>) rawMap);
        }
        return null;
    }

    private static String extractBenchmarkBreakdownUrl(Map<String, Object> resultData, Map<String, Object> snapshotData) {
        String skeletonUrl = readStringValue(resultData, "skeletonUrl");
        if (skeletonUrl != null) {
            return skeletonUrl;
        }
        return readStringValue(snapshotData, "skeletonUrl");
    }

    private static String readStringValue(Map<String, Object> source, String key) {
        if (source == null) {
            return null;
        }
        Object rawValue = source.get(key);
        return rawValue != null ? rawValue.toString() : null;
    }
}
