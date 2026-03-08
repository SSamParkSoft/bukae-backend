package com.java.bukae.agent.integration;

import com.java.bukae.agent.dto.request.AgentInterviewAnswerRequest;
import com.java.bukae.agent.dto.request.AgentJobCreateRequest;
import com.java.bukae.agent.dto.response.AgentJobResponse;
import com.java.bukae.agent.entity.AgentJob;
import com.java.bukae.agent.entity.JobStatus;
import com.java.bukae.agent.repository.AgentJobRepository;
import com.java.bukae.agent.service.AgentService;
import com.java.bukae.agent.event.AgentStatusMessageListener;
import com.java.bukae.agent.sse.AgentSseSessionRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.then;

@ActiveProfiles("test")
@DataJpaTest
@Import({AgentService.class, AgentStatusMessageListener.class})
class AgentLifecycleIntegrationTest {

    @MockitoBean
    private AgentSseSessionRegistry sseSessionRegistry;

    @Autowired
    private AgentService agentService;

    @Autowired
    private AgentStatusMessageListener agentStatusMessageListener;

    @Autowired
    private AgentJobRepository agentJobRepository;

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
        assertThat(createdJob.getStatus()).isEqualTo(JobStatus.PENDING);

        agentStatusMessageListener.consumeStatusMessage(Map.of(
                "job_id", jobId.toString(),
                "stage", "INTERVIEW_PENDING",
                "message", "어떤 타겟 고객을 원하시나요?"
        ));

        AgentJob waitingJob = getJob(jobId);
        assertThat(waitingJob.getStatus()).isEqualTo(JobStatus.WAITING_USER_INTERVIEW);
        then(sseSessionRegistry).should().broadcastLog(jobId, "INTERVIEW_PENDING", "어떤 타겟 고객을 원하시나요?");

        agentService.submitInterviewAnswer(jobId, userId, new AgentInterviewAnswerRequest("20대 직장인"));

        AgentJob analyzingJob = getJob(jobId);
        assertThat(analyzingJob.getStatus()).isEqualTo(JobStatus.ANALYZING);

        agentStatusMessageListener.consumeStatusMessage(Map.of(
                "job_id", jobId.toString(),
                "stage", "ANALYZING",
                "message", "분석 결과 저장",
                "skeletonUrl", "https://cdn.example.com/skeleton.json"
        ));

        AgentJob skeletonMergedJob = getJob(jobId);
        assertThat(skeletonMergedJob.getStatus()).isEqualTo(JobStatus.ANALYZING);
        assertThat(skeletonMergedJob.getResultData())
                .containsEntry("skeletonUrl", "https://cdn.example.com/skeleton.json");

        agentStatusMessageListener.consumeStatusMessage(Map.of(
                "job_id", jobId.toString(),
                "stage", "COMPLETED",
                "message", "완료되었습니다",
                "guideUrl", "https://cdn.example.com/guide.json",
                "scriptUrl", "https://cdn.example.com/script.md"
        ));

        AgentJob completedJob = getJob(jobId);
        assertThat(completedJob.getStatus()).isEqualTo(JobStatus.COMPLETED);
        assertThat(completedJob.getResultData())
                .containsEntry("skeletonUrl", "https://cdn.example.com/skeleton.json")
                .containsEntry("guideUrl", "https://cdn.example.com/guide.json")
                .containsEntry("scriptUrl", "https://cdn.example.com/script.md");
    }

    private AgentJob getJob(UUID jobId) {
        return agentJobRepository.findById(jobId).orElseThrow();
    }
}
