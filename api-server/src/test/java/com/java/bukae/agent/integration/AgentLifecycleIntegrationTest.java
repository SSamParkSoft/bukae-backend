package com.java.bukae.agent.integration;

import com.java.bukae.agent.dto.event.AgentJobLogEvent;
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
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.then;

@ActiveProfiles("test")
@DataJpaTest
@Import({AgentService.class, AgentWorkflowStateService.class, AgentRunJournalService.class, AgentHumanApprovalService.class, AgentStatusMessageListener.class})
@TestPropertySource(properties = "spring.datasource.url=jdbc:h2:mem:agentlifecycle;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE")
class AgentLifecycleIntegrationTest {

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
    @DisplayName("agent lifecycle: 생성부터 인터뷰 재개와 완료 반영까지 핵심 상태 전이가 이어져야 한다")
    void agentLifecycle_shouldFlowFromCreateToCompleted() {
        UUID userId = UUID.randomUUID();

        AgentJobResponse created = agentService.createAgentJob(
                userId,
                new AgentJobCreateRequest(
                        "https://www.youtube.com/shorts/example",
                        "https://example.com/product",
                        "핵심 소구점",
                        null
                )
        );

        UUID jobId = created.getJobId();
        AgentJob createdJob = getJob(jobId);
        AgentWorkflowState initialState = getWorkflowState(jobId);
        assertThat(createdJob.getStatus()).isEqualTo(JobStatus.PENDING);
        assertThat(initialState.getStateVersion()).isEqualTo(0L);
        assertThat(initialState.getSnapshotData()).containsEntry("videoUrl", "https://www.youtube.com/shorts/example");

        agentStatusMessageListener.consumeStatusMessage(Map.of(
                "job_id", jobId.toString(),
                "message_id", "msg-source",
                "state_version", 0L,
                "stage", "SOURCING_DONE",
                "message", "소싱 완료",
                "state_snapshot", Map.of(
                        "sourceVideoUrl", "https://cdn.example.com/source.mp4"
                )
        ));

        AgentJob sourcedJob = getJob(jobId);
        AgentWorkflowState sourcedState = getWorkflowState(jobId);
        assertThat(sourcedJob.getStatus()).isEqualTo(JobStatus.SOURCING);
        assertThat(sourcedState.getJobStatus()).isEqualTo(JobStatus.SOURCING);
        assertThat(sourcedState.getSnapshotData()).containsEntry("sourceVideoUrl", "https://cdn.example.com/source.mp4");

        agentStatusMessageListener.consumeStatusMessage(Map.of(
                "job_id", jobId.toString(),
                "message_id", "msg-interview",
                "state_version", 0L,
                "stage", "INTERVIEW_PENDING",
                "message", "어떤 타겟 고객을 원하시나요?"
        ));

        AgentJob waitingJob = getJob(jobId);
        AgentWorkflowState waitingState = getWorkflowState(jobId);
        assertThat(waitingJob.getStatus()).isEqualTo(JobStatus.WAITING_USER_INTERVIEW);
        assertThat(waitingState.getJobStatus()).isEqualTo(JobStatus.WAITING_USER_INTERVIEW);
        assertThat(waitingState.isInterviewPending()).isTrue();
        then(sseSessionRegistry).should().broadcastLog(eq(jobId), argThat(event ->
                event instanceof AgentJobLogEvent logEvent
                        && "INTERVIEW_PENDING".equals(logEvent.getStage())
                        && "어떤 타겟 고객을 원하시나요?".equals(logEvent.getMessage())
        ));

        agentService.submitInterviewAnswer(jobId, userId, new AgentInterviewAnswerRequest("20대 직장인"));

        AgentJob analyzingJob = getJob(jobId);
        AgentWorkflowState answerState = getWorkflowState(jobId);
        assertThat(analyzingJob.getStatus()).isEqualTo(JobStatus.ANALYZING);
        assertThat(answerState.getStateVersion()).isEqualTo(3L);
        assertThat(answerState.getSnapshotData()).containsEntry("latestInterviewAnswer", "20대 직장인");

        agentStatusMessageListener.consumeStatusMessage(Map.of(
                "job_id", jobId.toString(),
                "message_id", "msg-skeleton",
                "state_version", 3L,
                "stage", "ANALYZING",
                "message", "분석 결과 저장",
                "skeletonUrl", "https://cdn.example.com/skeleton.json"
        ));

        AgentJob skeletonMergedJob = getJob(jobId);
        AgentWorkflowState skeletonState = getWorkflowState(jobId);
        assertThat(skeletonMergedJob.getStatus()).isEqualTo(JobStatus.ANALYZING);
        assertThat(skeletonMergedJob.getResultData())
                .containsEntry("skeletonUrl", "https://cdn.example.com/skeleton.json");
        assertThat(skeletonState.getSnapshotData())
                .containsEntry("skeletonUrl", "https://cdn.example.com/skeleton.json");

        agentStatusMessageListener.consumeStatusMessage(Map.of(
                "job_id", jobId.toString(),
                "message_id", "msg-complete",
                "state_version", 3L,
                "stage", "COMPLETED",
                "message", "완료되었습니다",
                "guideUrl", "https://cdn.example.com/guide.json",
                "scriptUrl", "https://cdn.example.com/script.md"
        ));

        AgentJob completedJob = getJob(jobId);
        AgentWorkflowState completedState = getWorkflowState(jobId);
        assertThat(completedJob.getStatus()).isEqualTo(JobStatus.COMPLETED);
        assertThat(completedJob.getResultData())
                .containsEntry("skeletonUrl", "https://cdn.example.com/skeleton.json")
                .containsEntry("guideUrl", "https://cdn.example.com/guide.json")
                .containsEntry("scriptUrl", "https://cdn.example.com/script.md");
        assertThat(completedState.getJobStatus()).isEqualTo(JobStatus.COMPLETED);
        assertThat(completedState.getSnapshotData())
                .containsEntry("guideUrl", "https://cdn.example.com/guide.json")
                .containsEntry("scriptUrl", "https://cdn.example.com/script.md");
    }

    private AgentJob getJob(UUID jobId) {
        return agentJobRepository.findById(jobId).orElseThrow();
    }

    private AgentWorkflowState getWorkflowState(UUID jobId) {
        return agentWorkflowStateRepository.findById(jobId).orElseThrow();
    }
}
