package com.java.bukae.agent.event;

import com.java.bukae.agent.dto.message.AgentSourceCommandMessage;
import com.java.bukae.agent.entity.AgentJob;
import com.java.bukae.agent.entity.AgentWorkflowState;
import com.java.bukae.agent.entity.JobStatus;
import com.java.bukae.agent.service.AgentWorkflowStateService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class AgentMqEventListenerTest {

    @Mock
    private RabbitTemplate rabbitTemplate;

    @Mock
    private AgentWorkflowStateService agentWorkflowStateService;

    @InjectMocks
    private AgentMqEventListener agentMqEventListener;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(agentMqEventListener, "exchangeName", "studio.exchange");
        ReflectionTestUtils.setField(agentMqEventListener, "sourceRoutingKey", "agent.source.create");
        ReflectionTestUtils.setField(agentMqEventListener, "agentInterviewRoutingKey", "agent.interview.create");
    }

    @Test
    @DisplayName("AgentJobCreatedEvent는 source queue payload로 변환되어 발행된다")
    void handleAgentJobCreated_shouldPublishSourcePayload() {
        UUID jobId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        AgentJob job = AgentJob.builder()
                .id(jobId)
                .userId(userId)
                .status(JobStatus.PENDING)
                .videoUrl("https://www.youtube.com/shorts/example")
                .productInfoUrl("https://example.com/product")
                .productInfoText("상품 설명")
                .productImageUrls(List.of("https://cdn/image.png"))
                .build();
        given(agentWorkflowStateService.getByJobId(jobId)).willReturn(AgentWorkflowState.builder()
                .jobId(jobId)
                .stateVersion(0L)
                .workflowVersion("v1")
                .jobStatus(JobStatus.PENDING)
                .currentStage("PENDING")
                .snapshotData(new java.util.HashMap<>(java.util.Map.of(
                        "videoUrl", "https://www.youtube.com/shorts/example",
                        "productInfoUrl", "https://example.com/product",
                        "productInfoText", "상품 설명"
                )))
                .build());

        agentMqEventListener.handleAgentJobCreated(new AgentJobCreatedEvent(job));

        ArgumentCaptor<Object> payloadCaptor = ArgumentCaptor.forClass(Object.class);
        verify(rabbitTemplate).convertAndSend(
                org.mockito.ArgumentMatchers.eq("studio.exchange"),
                org.mockito.ArgumentMatchers.eq("agent.source.create"),
                payloadCaptor.capture()
        );

        assertThat(payloadCaptor.getValue()).isInstanceOf(AgentSourceCommandMessage.class);
        AgentSourceCommandMessage payload = (AgentSourceCommandMessage) payloadCaptor.getValue();
        assertThat(payload.getJob_id()).isEqualTo(jobId);
        assertThat(payload.getUser_id()).isEqualTo(userId);
        assertThat(payload.getVideo_url()).isEqualTo("https://www.youtube.com/shorts/example");
        assertThat(payload.getState_version()).isEqualTo(0L);
        assertThat(payload.getCommand_version()).isEqualTo(0L);
    }

    @Test
    @DisplayName("AgentInterviewAnswerSubmittedEvent는 interview queue 메시지로 발행된다")
    void handleInterviewAnswerSubmitted_shouldPublishInterviewMessage() {
        UUID jobId = UUID.randomUUID();

        agentMqEventListener.handleInterviewAnswerSubmitted(
                new AgentInterviewAnswerSubmittedEvent(
                        jobId,
                        "사용자 답변",
                        4L,
                        2L,
                        "v1",
                        "user_answer",
                        java.util.Map.of("latestInterviewAnswer", "사용자 답변")
                )
        );

        ArgumentCaptor<Object> messageCaptor = ArgumentCaptor.forClass(Object.class);
        verify(rabbitTemplate).convertAndSend(
                org.mockito.ArgumentMatchers.eq("studio.exchange"),
                org.mockito.ArgumentMatchers.eq("agent.interview.create"),
                messageCaptor.capture()
        );

        Object message = messageCaptor.getValue();
        assertThat(message).hasFieldOrProperty("message_id");
        assertThat(message).hasFieldOrPropertyWithValue("job_id", jobId);
        assertThat(message).hasFieldOrPropertyWithValue("state_version", 4L);
        assertThat(message).hasFieldOrPropertyWithValue("command_version", 2L);
        assertThat(message).hasFieldOrPropertyWithValue("workflow_version", "v1");
        assertThat(message).hasFieldOrPropertyWithValue("trigger_type", "user_answer");
        assertThat(message).hasFieldOrPropertyWithValue("answer", "사용자 답변");
        assertThat(message).hasFieldOrPropertyWithValue("state_snapshot", java.util.Map.of("latestInterviewAnswer", "사용자 답변"));
    }
}
