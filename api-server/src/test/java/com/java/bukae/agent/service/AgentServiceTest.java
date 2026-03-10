package com.java.bukae.agent.service;

import com.java.bukae.agent.dto.request.AgentInterviewAnswerRequest;
import com.java.bukae.agent.dto.request.AgentJobCreateRequest;
import com.java.bukae.agent.entity.AgentJob;
import com.java.bukae.agent.entity.AgentWorkflowState;
import com.java.bukae.agent.entity.JobStatus;
import com.java.bukae.agent.event.AgentInterviewAnswerSubmittedEvent;
import com.java.bukae.agent.event.AgentJobCreatedEvent;
import com.java.bukae.agent.repository.AgentJobRepository;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class AgentServiceTest {

    @Mock
    private AgentJobRepository agentJobRepository;

    @Mock
    private AgentWorkflowStateService agentWorkflowStateService;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @InjectMocks
    private AgentService agentService;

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
                .snapshotData(Map.of(
                        "currentQuestion", "질문",
                        "currentQuestionId", "question-1",
                        "currentTargetSlots", List.of("face_plan", "narration_type", "target_duration_sec", "target_audience"),
                        "filledSlots", Map.of("core_message", "핵심 메시지")
                ))
                .build();
        AgentWorkflowState afterAnswer = AgentWorkflowState.builder()
                .jobId(jobId)
                .stateVersion(3L)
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

        ArgumentCaptor<AgentInterviewAnswerSubmittedEvent> captor =
                ArgumentCaptor.forClass(AgentInterviewAnswerSubmittedEvent.class);
        verify(eventPublisher).publishEvent(captor.capture());
        assertThat(captor.getValue().jobId()).isEqualTo(jobId);
        assertThat(captor.getValue().answer()).isEqualTo("답변 내용");
        assertThat(captor.getValue().stateVersion()).isEqualTo(3L);
        assertThat(captor.getValue().workflowVersion()).isEqualTo("v1");
        assertThat(captor.getValue().stateSnapshot())
                .containsEntry("currentQuestion", "질문")
                .containsEntry("currentQuestionId", "question-1")
                .containsEntry("currentTargetSlots", List.of("face_plan", "narration_type", "target_duration_sec", "target_audience"))
                .containsEntry("latestInterviewAnswer", "답변 내용");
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
