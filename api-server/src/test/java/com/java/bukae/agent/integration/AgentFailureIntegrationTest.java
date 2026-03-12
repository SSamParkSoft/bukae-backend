package com.java.bukae.agent.integration;

import com.java.bukae.agent.dto.request.AgentInterviewAnswerRequest;
import com.java.bukae.agent.dto.request.AgentJobCreateRequest;
import com.java.bukae.agent.dto.response.AgentJobResponse;
import com.java.bukae.agent.entity.AgentJob;
import com.java.bukae.agent.entity.AgentWorkflowState;
import com.java.bukae.agent.entity.JobStatus;
import com.java.bukae.agent.repository.AgentJobRepository;
import com.java.bukae.agent.repository.AgentWorkflowStateRepository;
import com.java.bukae.agent.service.AgentRunJournalService;
import com.java.bukae.agent.service.AgentService;
import com.java.bukae.agent.service.AgentHumanApprovalService;
import com.java.bukae.agent.service.AgentWorkflowStateService;
import com.java.bukae.agent.event.AgentStatusMessageListener;
import com.java.bukae.agent.sse.AgentSseSessionRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verifyNoInteractions;

@ActiveProfiles("test")
@DataJpaTest
@Import({AgentService.class, AgentWorkflowStateService.class, AgentRunJournalService.class, AgentHumanApprovalService.class, AgentStatusMessageListener.class})
@TestPropertySource(properties = "spring.datasource.url=jdbc:h2:mem:agentfailure;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE")
class AgentFailureIntegrationTest {

    @MockitoBean
    private AgentSseSessionRegistry sseSessionRegistry;

    @Autowired
    private AgentService agentService;

    @Autowired
    private AgentStatusMessageListener agentStatusMessageListener;

    @Autowired
    private AgentJobRepository agentJobRepository;

    @Autowired
    private AgentWorkflowStateRepository agentWorkflowStateRepository;

    @Test
    @DisplayName("완료된 Job에 늦게 도착한 상태 메시지는 상태와 결과를 바꾸지 않는다")
    void lateStatusMessage_shouldBeIgnoredAfterCompleted() {
        UUID userId = UUID.randomUUID();
        AgentJobResponse created = agentService.createAgentJob(
                userId,
                new AgentJobCreateRequest(
                        "https://www.youtube.com/shorts/example",
                        null,
                        "핵심 소구점",
                        null
                )
        );

        UUID jobId = created.getJobId();

        agentStatusMessageListener.consumeStatusMessage(Map.of(
                "job_id", jobId.toString(),
                "stage", "COMPLETED",
                "message", "완료",
                "guideUrl", "https://cdn.example.com/guide.json",
                "scriptUrl", "https://cdn.example.com/script.md"
        ));

        clearInvocations(sseSessionRegistry);

        agentStatusMessageListener.consumeStatusMessage(Map.of(
                "job_id", jobId.toString(),
                "stage", "ANALYZING",
                "message", "늦게 도착한 분석 로그",
                "skeletonUrl", "https://cdn.example.com/late-skeleton.json"
        ));

        AgentJob completedJob = getJob(jobId);
        assertThat(completedJob.getStatus()).isEqualTo(JobStatus.COMPLETED);
        assertThat(completedJob.getResultData())
                .containsEntry("guideUrl", "https://cdn.example.com/guide.json")
                .containsEntry("scriptUrl", "https://cdn.example.com/script.md")
                .doesNotContainEntry("skeletonUrl", "https://cdn.example.com/late-skeleton.json");

        verifyNoInteractions(sseSessionRegistry);
    }

    @Test
    @DisplayName("동일한 message_id로 재배달된 상태 메시지는 workflow state와 결과를 다시 변경하지 않는다")
    void duplicateStatusMessage_shouldBeIgnoredByMessageId() {
        UUID userId = UUID.randomUUID();
        AgentJobResponse created = agentService.createAgentJob(
                userId,
                new AgentJobCreateRequest(
                        "https://www.youtube.com/shorts/example",
                        null,
                        "핵심 소구점",
                        null
                )
        );

        UUID jobId = created.getJobId();

        agentStatusMessageListener.consumeStatusMessage(Map.of(
                "job_id", jobId.toString(),
                "message_id", "msg-1",
                "stage", "ANALYZING",
                "message", "분석 결과 저장",
                "skeletonUrl", "https://cdn.example.com/skeleton.json"
        ));

        AgentWorkflowState firstState = getWorkflowState(jobId);
        long firstVersion = firstState.getStateVersion();

        clearInvocations(sseSessionRegistry);

        agentStatusMessageListener.consumeStatusMessage(Map.of(
                "job_id", jobId.toString(),
                "message_id", "msg-1",
                "stage", "ANALYZING",
                "message", "분석 결과 저장",
                "skeletonUrl", "https://cdn.example.com/skeleton.json"
        ));

        AgentJob job = getJob(jobId);
        AgentWorkflowState duplicatedState = getWorkflowState(jobId);

        assertThat(job.getResultData()).containsEntry("skeletonUrl", "https://cdn.example.com/skeleton.json");
        assertThat(duplicatedState.getStateVersion()).isEqualTo(firstVersion);
        verifyNoInteractions(sseSessionRegistry);
    }

    @Test
    @DisplayName("더 최신 resume command가 발행된 뒤 이전 state_version의 상태 메시지는 무시한다")
    void staleStateVersionStatus_shouldBeIgnored() {
        UUID userId = UUID.randomUUID();
        AgentJobResponse created = agentService.createAgentJob(
                userId,
                new AgentJobCreateRequest(
                        "https://www.youtube.com/shorts/example",
                        null,
                        "핵심 소구점",
                        null
                )
        );

        UUID jobId = created.getJobId();

        agentStatusMessageListener.consumeStatusMessage(Map.of(
                "job_id", jobId.toString(),
                "message_id", "msg-interview",
                "state_version", 0L,
                "stage", "INTERVIEW_PENDING",
                "message", "질문",
                "question", "질문"
        ));

        agentService.submitInterviewAnswer(jobId, userId, new AgentInterviewAnswerRequest("답변"));
        clearInvocations(sseSessionRegistry);

        agentStatusMessageListener.consumeStatusMessage(Map.of(
                "job_id", jobId.toString(),
                "message_id", "msg-stale",
                "state_version", 0L,
                "stage", "ANALYZING",
                "message", "오래된 분석 결과",
                "skeletonUrl", "https://cdn.example.com/stale-skeleton.json"
        ));

        AgentJob job = getJob(jobId);
        AgentWorkflowState workflowState = getWorkflowState(jobId);

        assertThat(job.getResultData()).isNullOrEmpty();
        assertThat(workflowState.getLastMessageId()).isEqualTo("msg-interview");
        verifyNoInteractions(sseSessionRegistry);
    }

    @Test
    @DisplayName("인터뷰 대기 상태가 아닌 Job에는 답변 제출을 거절하고 상태를 유지한다")
    void submitInterviewAnswer_shouldRejectWhenJobIsNotWaitingInterview() {
        UUID userId = UUID.randomUUID();
        AgentJobResponse created = agentService.createAgentJob(
                userId,
                new AgentJobCreateRequest(
                        "https://www.youtube.com/shorts/example",
                        null,
                        "핵심 소구점",
                        null
                )
        );

        UUID jobId = created.getJobId();

        assertThatThrownBy(() -> agentService.submitInterviewAnswer(
                jobId,
                userId,
                new AgentInterviewAnswerRequest("답변")
        ))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("답변을 기다리는 상태");

        AgentJob pendingJob = getJob(jobId);
        assertThat(pendingJob.getStatus()).isEqualTo(JobStatus.PENDING);
    }

    @Test
    @DisplayName("DLQ 실패 마감은 non-terminal Job을 FAILED로 전환하고 에러 메시지를 남긴다")
    void markJobFailedFromDlq_shouldPersistFailedState() {
        UUID userId = UUID.randomUUID();
        AgentJobResponse created = agentService.createAgentJob(
                userId,
                new AgentJobCreateRequest(
                        "https://www.youtube.com/shorts/example",
                        null,
                        "핵심 소구점",
                        null
                )
        );

        UUID jobId = created.getJobId();
        boolean changed = agentService.markJobFailedFromDlq(jobId, "DLQ retry exhausted");

        AgentJob failedJob = getJob(jobId);
        AgentWorkflowState failedState = getWorkflowState(jobId);
        assertThat(changed).isTrue();
        assertThat(failedJob.getStatus()).isEqualTo(JobStatus.FAILED);
        assertThat(failedJob.getErrorMessage()).isEqualTo("DLQ retry exhausted");
        assertThat(failedState.getJobStatus()).isEqualTo(JobStatus.FAILED);
        assertThat(failedState.getErrorMessage()).isEqualTo("DLQ retry exhausted");
    }

    private AgentJob getJob(UUID jobId) {
        return agentJobRepository.findById(jobId).orElseThrow();
    }

    private AgentWorkflowState getWorkflowState(UUID jobId) {
        return agentWorkflowStateRepository.findById(jobId).orElseThrow();
    }
}
