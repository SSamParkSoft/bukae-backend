package com.java.bukae.agent.service;

import com.java.bukae.agent.dto.request.AgentInterviewAnswerRequest;
import com.java.bukae.agent.dto.request.AgentJobCreateRequest;
import com.java.bukae.agent.entity.AgentJob;
import com.java.bukae.agent.entity.AgentHumanApproval;
import com.java.bukae.agent.entity.AgentRun;
import com.java.bukae.agent.entity.AgentWorkflowState;
import com.java.bukae.agent.entity.JobStatus;
import com.java.bukae.agent.event.AgentInterviewAnswerSubmittedEvent;
import com.java.bukae.agent.event.AgentJobCreatedEvent;
import com.java.bukae.agent.repository.AgentJobRepository;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class AgentServiceTest {

    @Mock
    private AgentJobRepository agentJobRepository;

    @Mock
    private AgentWorkflowStateService agentWorkflowStateService;

    @Mock
    private AgentRunJournalService agentRunJournalService;

    @Mock
    private AgentHumanApprovalService agentHumanApprovalService;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @InjectMocks
    private AgentService agentService;

    @BeforeEach
    void setUp() {
        lenient().when(agentRunJournalService.findLatestByJobId(org.mockito.ArgumentMatchers.any()))
                .thenReturn(Optional.empty());
        lenient().when(agentRunJournalService.buildNodeSummary(org.mockito.ArgumentMatchers.any()))
                .thenReturn(Map.of());
        lenient().when(agentHumanApprovalService.findLatestPendingByJobId(org.mockito.ArgumentMatchers.any()))
                .thenReturn(Optional.empty());
    }

    @Test
    @DisplayName("agent job 생성은 DB 저장 후 AgentJobCreatedEvent를 발행해야 한다")
    void createAgentJob_shouldPublishCreatedEvent() {
        UUID userId = UUID.randomUUID();
        AgentJobCreateRequest request = new AgentJobCreateRequest(
                "https://www.youtube.com/shorts/example",
                "https://example.com/product",
                "상품 설명",
                null
        );

        given(agentJobRepository.save(any(AgentJob.class)))
                .willAnswer(invocation -> {
                    AgentJob job = invocation.getArgument(0, AgentJob.class);
                    return AgentJob.builder()
                            .id(UUID.randomUUID())
                            .userId(job.getUserId())
                            .status(job.getStatus())
                            .videoUrl(job.getVideoUrl())
                            .productInfoUrl(job.getProductInfoUrl())
                            .productInfoText(job.getProductInfoText())
                            .productImageUrls(job.getProductImageUrls())
                            .build();
                });

        agentService.createAgentJob(userId, request);

        verify(agentWorkflowStateService).initializeForJob(any(AgentJob.class));

        ArgumentCaptor<AgentJobCreatedEvent> captor = ArgumentCaptor.forClass(AgentJobCreatedEvent.class);
        verify(eventPublisher).publishEvent(captor.capture());
        assertThat(captor.getValue().job().getUserId()).isEqualTo(userId);
        assertThat(captor.getValue().job().getVideoUrl()).isEqualTo(request.getVideoUrl());
    }

    @Test
    @DisplayName("job 조회 응답은 workflow snapshot의 run/review/fact graph 요약을 포함해야 한다")
    void getAgentJob_shouldIncludeWorkflowRuntimeSummary() {
        UUID userId = UUID.randomUUID();
        UUID jobId = UUID.randomUUID();
        AgentJob job = AgentJob.builder()
                .id(jobId)
                .userId(userId)
                .status(JobStatus.ANALYZING)
                .videoUrl("https://www.youtube.com/shorts/example")
                .resultData(Map.of("skeletonUrl", "https://cdn.example.com/skeleton.json"))
                .build();
        AgentWorkflowState workflowState = AgentWorkflowState.builder()
                .jobId(jobId)
                .stateVersion(3L)
                .workflowVersion("v2")
                .jobStatus(JobStatus.ANALYZING)
                .currentStage("ANALYZING")
                .snapshotData(Map.of(
                        "runMetadata", Map.of("run_id", "run-1", "terminal_status", "RUNNING"),
                        "reviewReports", List.of(
                                Map.of("review_type", "brief", "status", "completed"),
                                Map.of("review_type", "output", "status", "completed", "approved", true)
                        ),
                        "factGraph", Map.of("product", Map.of("product_name", "CleanBot R7 Pro"))
                ))
                .build();

        given(agentJobRepository.findById(jobId)).willReturn(Optional.of(job));
        given(agentWorkflowStateService.findByJobId(jobId)).willReturn(Optional.of(workflowState));
        given(agentRunJournalService.findLatestByJobId(jobId)).willReturn(Optional.of(
                AgentRun.builder()
                        .runId(UUID.fromString("123e4567-e89b-12d3-a456-426614174000"))
                        .jobId(jobId)
                        .workflowVersion("v2")
                        .status("RUNNING")
                        .activeCommandVersion(4L)
                        .stateVersion(7L)
                        .lastCheckpointStage("shot_strategist")
                        .recoveryAttempts(1)
                        .build()
        ));
        given(agentRunJournalService.buildNodeSummary(UUID.fromString("123e4567-e89b-12d3-a456-426614174000")))
                .willReturn(Map.of(
                        "latest_node", Map.of("node_name", "shot_strategist", "status", "completed"),
                        "node_counts", Map.of("total", 5, "completed", 4, "failed", 0, "started", 1)
                ));
        given(agentHumanApprovalService.findLatestPendingByJobId(jobId)).willReturn(Optional.of(
                AgentHumanApproval.required(UUID.randomUUID(), jobId, "claim_safety", "approval required")
        ));

        var response = agentService.getAgentJob(jobId, userId);

        assertThat(response.getRunSummary())
                .containsEntry("command_version", 4L)
                .containsEntry("workflow_version", "v2")
                .containsKey("run_id")
                .containsKey("pending_approval")
                .containsKey("latest_node")
                .containsKey("node_counts");
        assertThat(response.getLatestReview()).containsEntry("review_type", "output");
        assertThat(response.getFactGraphSummary()).containsKey("product");
        assertThat(response.getBenchmarkBreakdownUrl()).isEqualTo("https://cdn.example.com/skeleton.json");
    }

    @Test
    @DisplayName("agent job 생성은 상품 URL/텍스트/이미지 URL을 정규화해서 저장해야 한다")
    void createAgentJob_shouldNormalizeOptionalInputs() {
        UUID userId = UUID.randomUUID();
        AgentJobCreateRequest request = new AgentJobCreateRequest(
                "  https://www.youtube.com/shorts/example  ",
                "  www.example.com/product  ",
                "   핵심 상품 설명   ",
                List.of(" https://img.example.com/a.jpg ", " ", "www.example.com/img-b.jpg")
        );

        given(agentJobRepository.save(any(AgentJob.class)))
                .willAnswer(invocation -> invocation.getArgument(0, AgentJob.class));

        agentService.createAgentJob(userId, request);

        ArgumentCaptor<AgentJobCreatedEvent> captor = ArgumentCaptor.forClass(AgentJobCreatedEvent.class);
        verify(eventPublisher).publishEvent(captor.capture());
        AgentJob savedJob = captor.getValue().job();
        assertThat(savedJob.getVideoUrl()).isEqualTo("https://www.youtube.com/shorts/example");
        assertThat(savedJob.getProductInfoUrl()).isEqualTo("https://www.example.com/product");
        assertThat(savedJob.getProductInfoText()).isEqualTo("핵심 상품 설명");
        assertThat(savedJob.getProductImageUrls())
                .containsExactly("https://img.example.com/a.jpg", "https://www.example.com/img-b.jpg");
    }

    @Test
    @DisplayName("인터뷰 답변 제출은 소유권과 상태를 확인한 뒤 AFTER_COMMIT 이벤트를 발행해야 한다")
    void submitInterviewAnswer_shouldPublishAfterCommitEvent() {
        UUID userId = UUID.randomUUID();
        UUID jobId = UUID.randomUUID();
        AgentJob job = AgentJob.builder()
                .id(jobId)
                .userId(userId)
                .status(JobStatus.WAITING_USER_INTERVIEW)
                .videoUrl("https://www.youtube.com/shorts/example")
                .build();

        given(agentJobRepository.findById(jobId)).willReturn(Optional.of(job));
        AgentWorkflowState beforeAnswer = AgentWorkflowState.builder()
                .jobId(jobId)
                .stateVersion(2L)
                .workflowVersion("v1")
                .jobStatus(JobStatus.WAITING_USER_INTERVIEW)
                .currentStage("INTERVIEW_PENDING")
                .snapshotData(Map.ofEntries(
                        Map.entry("currentQuestion", "질문"),
                        Map.entry("currentQuestionId", "question-1"),
                        Map.entry("currentTargetSlots", List.of("face_plan", "narration_type", "target_duration_sec", "target_audience")),
                        Map.entry("targetSlots", List.of("face_plan", "narration_type", "target_duration_sec", "target_audience")),
                        Map.entry("currentInterviewMode", "phase1_batch"),
                        Map.entry("conversationMode", "slot_collection"),
                        Map.entry("questionType", "phase1_batch"),
                        Map.entry("pendingConfirmation", Map.of(
                                "slots", Map.of("face_plan", "얼굴 노출"),
                                "slot_preferences", Map.of()
                        )),
                        Map.entry("isFinalConfirmDone", false),
                        Map.entry("decisionCards", List.of(Map.of("slot", "face_plan", "priority", 10))),
                        Map.entry("openDecisions", List.of(Map.of("slot", "face_plan"))),
                        Map.entry("interviewTurnIndex", 3),
                        Map.entry("approvedBrief", false),
                        Map.entry("claimSafetyReport", Map.of("status", "ok")),
                        Map.entry("filledSlots", Map.of("core_message", "핵심 메시지"))
                ))
                .build();
        AgentWorkflowState afterAnswer = AgentWorkflowState.builder()
                .jobId(jobId)
                .stateVersion(3L)
                .activeCommandVersion(3L)
                .workflowVersion("v1")
                .jobStatus(JobStatus.ANALYZING)
                .currentStage("ANALYZING")
                .snapshotData(Map.of(
                        "stateVersion", 3L,
                        "currentStage", "ANALYZING",
                        "filledSlots", Map.of("core_message", "핵심 메시지"),
                        "latestInterviewAnswer", "답변 내용"
                ))
                .build();
        given(agentWorkflowStateService.getByJobId(jobId)).willReturn(beforeAnswer, afterAnswer);

        agentService.submitInterviewAnswer(jobId, userId, new AgentInterviewAnswerRequest("답변 내용"));

        assertThat(job.getStatus()).isEqualTo(JobStatus.ANALYZING);
        verify(agentWorkflowStateService).recordInterviewAnswer(jobId, "답변 내용");
        verify(agentRunJournalService).resumeLatestRun(jobId, 3L, 3L, "v1", 60);

        ArgumentCaptor<AgentInterviewAnswerSubmittedEvent> captor =
                ArgumentCaptor.forClass(AgentInterviewAnswerSubmittedEvent.class);
        verify(eventPublisher).publishEvent(captor.capture());
        assertThat(captor.getValue().jobId()).isEqualTo(jobId);
        assertThat(captor.getValue().answer()).isEqualTo("답변 내용");
        assertThat(captor.getValue().stateVersion()).isEqualTo(3L);
        assertThat(captor.getValue().commandVersion()).isEqualTo(3L);
        assertThat(captor.getValue().workflowVersion()).isEqualTo("v1");
        assertThat(captor.getValue().triggerType()).isEqualTo("user_answer");
        assertThat(captor.getValue().stateSnapshot())
                .containsEntry("currentQuestion", "질문")
                .containsEntry("currentQuestionId", "question-1")
                .containsEntry("currentTargetSlots", List.of("face_plan", "narration_type", "target_duration_sec", "target_audience"))
                .containsEntry("targetSlots", List.of("face_plan", "narration_type", "target_duration_sec", "target_audience"))
                .containsEntry("currentInterviewMode", "phase1_batch")
                .containsEntry("conversationMode", "slot_collection")
                .containsEntry("questionType", "phase1_batch")
                .containsKey("pendingConfirmation")
                .containsEntry("isFinalConfirmDone", false)
                .containsEntry("decisionCards", List.of(Map.of("slot", "face_plan", "priority", 10)))
                .containsEntry("openDecisions", List.of(Map.of("slot", "face_plan")))
                .containsEntry("interviewTurnIndex", 3)
                .containsEntry("approvedBrief", false)
                .containsEntry("claimSafetyReport", Map.of("status", "ok"))
                .containsEntry("latestInterviewAnswer", "답변 내용");
    }

    @Test
    @DisplayName("인터뷰 답변 제출은 control turn의 빈 targetSlots도 resume snapshot에 유지해야 한다")
    void submitInterviewAnswer_shouldPreserveEmptyTargetSlotsForControlTurn() {
        UUID userId = UUID.randomUUID();
        UUID jobId = UUID.randomUUID();
        AgentJob job = AgentJob.builder()
                .id(jobId)
                .userId(userId)
                .status(JobStatus.WAITING_USER_INTERVIEW)
                .videoUrl("https://www.youtube.com/shorts/example")
                .build();

        given(agentJobRepository.findById(jobId)).willReturn(Optional.of(job));
        AgentWorkflowState beforeAnswer = AgentWorkflowState.builder()
                .jobId(jobId)
                .stateVersion(7L)
                .workflowVersion("v2")
                .jobStatus(JobStatus.WAITING_USER_INTERVIEW)
                .currentStage("INTERVIEW_PENDING")
                .snapshotData(Map.ofEntries(
                        Map.entry("currentQuestion", "지금까지 들은 내용을 이렇게 정리했어요. 맞으면 '이대로 진행'이라고 답해 주세요."),
                        Map.entry("currentQuestionId", "question-brief"),
                        Map.entry("currentTargetSlots", List.of()),
                        Map.entry("targetSlots", List.of()),
                        Map.entry("currentInterviewMode", "brief_review"),
                        Map.entry("conversationMode", "brief_review"),
                        Map.entry("questionType", "brief_review"),
                        Map.entry("approvedBrief", false),
                        Map.entry("filledSlots", Map.of("target_audience", "40대 주부"))
                ))
                .build();
        AgentWorkflowState afterAnswer = AgentWorkflowState.builder()
                .jobId(jobId)
                .stateVersion(8L)
                .activeCommandVersion(8L)
                .workflowVersion("v2")
                .jobStatus(JobStatus.ANALYZING)
                .currentStage("ANALYZING")
                .snapshotData(Map.of(
                        "stateVersion", 8L,
                        "currentStage", "ANALYZING",
                        "filledSlots", Map.of("target_audience", "40대 주부"),
                        "latestInterviewAnswer", "이대로 진행"
                ))
                .build();
        given(agentWorkflowStateService.getByJobId(jobId)).willReturn(beforeAnswer, afterAnswer);

        agentService.submitInterviewAnswer(jobId, userId, new AgentInterviewAnswerRequest("이대로 진행"));

        ArgumentCaptor<AgentInterviewAnswerSubmittedEvent> captor =
                ArgumentCaptor.forClass(AgentInterviewAnswerSubmittedEvent.class);
        verify(eventPublisher).publishEvent(captor.capture());
        assertThat(captor.getValue().stateSnapshot())
                .containsEntry("currentInterviewMode", "brief_review")
                .containsEntry("conversationMode", "brief_review")
                .containsEntry("questionType", "brief_review")
                .containsEntry("currentTargetSlots", List.of())
                .containsEntry("targetSlots", List.of())
                .containsEntry("approvedBrief", false)
                .containsEntry("latestInterviewAnswer", "이대로 진행");
    }

    @Test
    @DisplayName("인터뷰 답변 제출은 타인 Job이면 ACCESS_DENIED를 던진다")
    void submitInterviewAnswer_shouldThrowAccessDenied_whenOwnerMismatch() {
        UUID ownerId = UUID.randomUUID();
        UUID requesterId = UUID.randomUUID();
        UUID jobId = UUID.randomUUID();
        AgentJob job = AgentJob.builder()
                .id(jobId)
                .userId(ownerId)
                .status(JobStatus.WAITING_USER_INTERVIEW)
                .videoUrl("https://www.youtube.com/shorts/example")
                .build();

        given(agentJobRepository.findById(jobId)).willReturn(Optional.of(job));

        assertThatThrownBy(() -> agentService.submitInterviewAnswer(
                jobId, requesterId, new AgentInterviewAnswerRequest("답변")))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.ACCESS_DENIED);
    }

    @Test
    @DisplayName("종료된 Job의 지연 상태 메시지는 처리하지 않는다")
    void shouldProcessStatusMessage_shouldReturnFalse_whenJobAlreadyCompleted() {
        UUID jobId = UUID.randomUUID();
        AgentJob job = AgentJob.builder()
                .id(jobId)
                .userId(UUID.randomUUID())
                .status(JobStatus.COMPLETED)
                .videoUrl("https://www.youtube.com/shorts/example")
                .build();

        given(agentJobRepository.findById(jobId)).willReturn(Optional.of(job));

        boolean shouldProcess = agentService.shouldProcessStatusMessage(jobId, "ANALYZING");

        assertThat(shouldProcess).isFalse();
    }

    @Test
    @DisplayName("이미 종료된 Job에는 결과 데이터 병합이 들어와도 상태와 결과를 유지한다")
    void updateJobResult_shouldIgnoreLateUpdate_whenJobAlreadyTerminal() {
        UUID jobId = UUID.randomUUID();
        AgentJob job = AgentJob.builder()
                .id(jobId)
                .userId(UUID.randomUUID())
                .status(JobStatus.COMPLETED)
                .videoUrl("https://www.youtube.com/shorts/example")
                .build();

        given(agentJobRepository.findById(jobId)).willReturn(Optional.of(job));

        agentService.updateJobResult(jobId, null, null, "https://cdn/skeleton.json", null, null);

        assertThat(job.getStatus()).isEqualTo(JobStatus.COMPLETED);
        assertThat(job.getResultData()).isNull();
    }

    @Test
    @DisplayName("DLQ 실패 마감은 workflow state에도 FAILED를 기록해야 한다")
    void markJobFailedFromDlq_shouldRecordWorkflowFailure() {
        UUID jobId = UUID.randomUUID();
        AgentJob job = AgentJob.builder()
                .id(jobId)
                .userId(UUID.randomUUID())
                .status(JobStatus.ANALYZING)
                .videoUrl("https://www.youtube.com/shorts/example")
                .build();

        given(agentJobRepository.findById(jobId)).willReturn(Optional.of(job));

        boolean marked = agentService.markJobFailedFromDlq(jobId, "dlq error");

        assertThat(marked).isTrue();
        verify(agentWorkflowStateService).recordFailure(jobId, "DLQ_FAILED", "dlq error");
    }
}
