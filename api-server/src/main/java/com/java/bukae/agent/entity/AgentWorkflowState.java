package com.java.bukae.agent.entity;

import com.java.bukae.common.BaseTimeEntity;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "agent_workflow_states")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class AgentWorkflowState extends BaseTimeEntity {

    private static final int MAX_RECENT_MESSAGE_IDS = 20;

    @Id
    @Column(columnDefinition = "uuid")
    private UUID jobId;

    @Column(nullable = false)
    @Builder.Default
    private long stateVersion = 0L;

    @Column(nullable = false)
    @Builder.Default
    private long activeCommandVersion = 0L;

    @Column(nullable = false, length = 50)
    @Builder.Default
    private String workflowVersion = "v1";

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private JobStatus jobStatus;

    @Column(nullable = false, length = 100)
    private String currentStage;

    @Column(columnDefinition = "TEXT")
    private String currentQuestion;

    @Column(nullable = false)
    @Builder.Default
    private boolean interviewPending = false;

    @Column(length = 100)
    private String lastEventType;

    @Column(length = 100)
    private String lastMessageId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column
    @Builder.Default
    private List<String> recentMessageIds = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column
    private Map<String, Object> snapshotData;

    @Column(columnDefinition = "TEXT")
    private String errorMessage;

    public static AgentWorkflowState initialize(AgentJob job) {
        Map<String, Object> initialSnapshot = new HashMap<>();
        initialSnapshot.put("videoUrl", job.getVideoUrl());
        initialSnapshot.put("productInfoUrl", job.getProductInfoUrl());
        initialSnapshot.put("productInfoText", job.getProductInfoText());
        initialSnapshot.put("productImageUrls", job.getProductImageUrls());

        return AgentWorkflowState.builder()
                .jobId(job.getId())
                .jobStatus(job.getStatus())
                .currentStage(job.getStatus().name())
                .lastEventType("JOB_CREATED")
                .snapshotData(initialSnapshot)
                .build()
                .synchronizeSnapshotMetadata();
    }

    public void recordInterviewAnswer(String answer) {
        incrementStateVersion();
        this.activeCommandVersion = this.stateVersion;
        this.jobStatus = JobStatus.ANALYZING;
        this.currentStage = JobStatus.ANALYZING.name();
        this.interviewPending = false;
        this.currentQuestion = null;
        this.lastEventType = "INTERVIEW_ANSWER_SUBMITTED";

        Map<String, Object> snapshot = getOrCreateSnapshot();
        snapshot.put("latestInterviewAnswer", answer);
        synchronizeSnapshotMetadata();
    }

    public void recordStatusEvent(
            String stage,
            String messageId,
            String message,
            JobStatus nextJobStatus,
            String currentQuestion,
            Map<String, Object> snapshotPatch
    ) {
        incrementStateVersion();
        this.currentStage = stage;
        this.lastEventType = stage;
        this.currentQuestion = currentQuestion;
        this.interviewPending = JobStatus.WAITING_USER_INTERVIEW.equals(nextJobStatus);
        this.jobStatus = nextJobStatus;
        rememberMessageId(messageId);

        if (nextJobStatus == JobStatus.FAILED) {
            this.errorMessage = message;
        }

        Map<String, Object> snapshot = getOrCreateSnapshot();
        if (message != null) {
            snapshot.put("lastStatusMessage", message);
        }
        if (snapshotPatch != null && !snapshotPatch.isEmpty()) {
            snapshot.putAll(snapshotPatch);
        }
        synchronizeSnapshotMetadata();
    }

    public void recordFailure(String eventType, String errorMessage) {
        incrementStateVersion();
        this.jobStatus = JobStatus.FAILED;
        this.currentStage = JobStatus.FAILED.name();
        this.lastEventType = eventType;
        this.interviewPending = false;
        this.errorMessage = errorMessage;

        Map<String, Object> snapshot = getOrCreateSnapshot();
        snapshot.put("lastStatusMessage", errorMessage);
        synchronizeSnapshotMetadata();
    }

    public void prepareRecoveryCommand(int recoveryAttempts) {
        this.activeCommandVersion += 1L;
        this.lastEventType = "RECOVERY_REQUESTED";

        Map<String, Object> snapshot = getOrCreateSnapshot();
        snapshot.put("recoveryRequestedAt", java.time.LocalDateTime.now().toString());
        snapshot.put("recoveryAttempts", recoveryAttempts);

        mergeRunMetadata(Map.of(
                "command_version", this.activeCommandVersion,
                "last_event_type", "RECOVERY_REQUESTED",
                "recovery_attempts", recoveryAttempts
        ));
        synchronizeSnapshotMetadata();
    }

    public void recordControlEvent(
            String eventType,
            String messageId,
            Long commandVersion,
            Long aiStateVersion,
            String workflowVersion,
            String stageHint,
            Map<String, Object> snapshotPatch
    ) {
        this.lastEventType = eventType;
        rememberMessageId(messageId);

        if (commandVersion != null && commandVersion > this.activeCommandVersion) {
            this.activeCommandVersion = commandVersion;
        }
        if (workflowVersion != null && !workflowVersion.isBlank()) {
            this.workflowVersion = workflowVersion;
        }
        if (stageHint != null && !stageHint.isBlank()) {
            this.currentStage = stageHint;
        }

        Map<String, Object> snapshot = getOrCreateSnapshot();
        if (snapshotPatch != null && !snapshotPatch.isEmpty()) {
            snapshot.putAll(snapshotPatch);
        }
        if (aiStateVersion != null) {
            snapshot.put("latestAiStateVersion", aiStateVersion);
        }
        synchronizeSnapshotMetadata();
    }

    public boolean hasProcessedMessage(String messageId) {
        return messageId != null
                && (messageId.equals(this.lastMessageId) || getOrCreateRecentMessageIds().contains(messageId));
    }

    public boolean isStaleStatusEvent(Long incomingStateVersion) {
        return incomingStateVersion != null && incomingStateVersion < this.activeCommandVersion;
    }

    public boolean isOutOfOrderStage(Long incomingStateVersion, String incomingStage) {
        if (incomingStateVersion == null || incomingStage == null) {
            return false;
        }
        if (incomingStateVersion != this.activeCommandVersion) {
            return false;
        }

        Integer currentOrder = stageOrder(this.currentStage);
        Integer incomingOrder = stageOrder(incomingStage);
        if (currentOrder == null || incomingOrder == null) {
            return false;
        }

        return incomingOrder < currentOrder;
    }

    private Map<String, Object> getOrCreateSnapshot() {
        if (snapshotData == null) {
            snapshotData = new HashMap<>();
        } else if (!(snapshotData instanceof HashMap)) {
            snapshotData = new HashMap<>(snapshotData);
        }
        return snapshotData;
    }

    private List<String> getOrCreateRecentMessageIds() {
        if (recentMessageIds == null) {
            recentMessageIds = new ArrayList<>();
        } else if (!(recentMessageIds instanceof ArrayList)) {
            recentMessageIds = new ArrayList<>(recentMessageIds);
        }
        return recentMessageIds;
    }

    private void incrementStateVersion() {
        this.stateVersion += 1L;
    }

    private Integer stageOrder(String stage) {
        if (stage == null) {
            return null;
        }
        return switch (stage.toUpperCase()) {
            case "PENDING" -> 0;
            case "INIT" -> 1;
            case "SOURCING" -> 2;
            case "SOURCING_DONE" -> 3;
            case "ANALYZING" -> 4;
            case "VIDEO_ANALYZED" -> 5;
            case "INTERVIEW_PENDING" -> 6;
            case "COMPLETED", "FAILED" -> 7;
            default -> null;
        };
    }

    @SuppressWarnings("unchecked")
    public void mergeRunMetadata(Map<String, Object> patch) {
        if (patch == null || patch.isEmpty()) {
            return;
        }
        Map<String, Object> snapshot = getOrCreateSnapshot();
        Object rawRunMetadata = snapshot.get("runMetadata");
        Map<String, Object> runMetadata = rawRunMetadata instanceof Map<?, ?> rawMap
                ? new HashMap<>((Map<String, Object>) rawMap)
                : new HashMap<>();
        runMetadata.putAll(patch);
        snapshot.put("runMetadata", runMetadata);
    }

    private AgentWorkflowState synchronizeSnapshotMetadata() {
        Map<String, Object> snapshot = getOrCreateSnapshot();
        snapshot.put("stateVersion", this.stateVersion);
        snapshot.put("workflowVersion", this.workflowVersion);
        snapshot.put("activeCommandVersion", this.activeCommandVersion);
        snapshot.put("currentStage", this.currentStage);
        snapshot.put("jobStatus", this.jobStatus.name());
        snapshot.put("interviewPending", this.interviewPending);
        if (this.currentQuestion != null) {
            snapshot.put("currentQuestion", this.currentQuestion);
        } else {
            snapshot.remove("currentQuestion");
            snapshot.remove("currentQuestionId");
            snapshot.remove("currentTargetSlots");
            snapshot.remove("targetSlots");
            snapshot.remove("currentInterviewMode");
            snapshot.remove("conversationMode");
            snapshot.remove("questionType");
            snapshot.remove("pendingConfirmation");
            snapshot.remove("interviewStrategyContext");
        }
        return this;
    }

    private void rememberMessageId(String messageId) {
        if (messageId == null || messageId.isBlank()) {
            return;
        }

        this.lastMessageId = messageId;
        List<String> recent = getOrCreateRecentMessageIds();
        recent.remove(messageId);
        recent.add(messageId);
        if (recent.size() > MAX_RECENT_MESSAGE_IDS) {
            recent.subList(0, recent.size() - MAX_RECENT_MESSAGE_IDS).clear();
        }
    }
}
