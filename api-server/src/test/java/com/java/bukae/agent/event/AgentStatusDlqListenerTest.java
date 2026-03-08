package com.java.bukae.agent.event;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.agent.service.AgentService;
import com.java.bukae.common.notification.SlackWebhookService;
import com.rabbitmq.client.Channel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class AgentStatusDlqListenerTest {

    @Mock
    private AgentService agentService;

    @Mock
    private SlackWebhookService slackWebhookService;

    @Mock
    private Channel channel;

    private AgentStatusDlqListener listener;

    @BeforeEach
    void setUp() {
        listener = new AgentStatusDlqListener(agentService, new ObjectMapper(), slackWebhookService);
        ReflectionTestUtils.setField(listener, "agentStatusQueueName", "agent.status.queue");
    }

    @Test
    @DisplayName("agent status DLQ 메시지는 job을 FAILED 마감 시도하고 Slack 알림 후 ack 한다")
    void handleAgentStatusQueueFailure_shouldFailJobAndAck() throws Exception {
        UUID jobId = UUID.randomUUID();
        Message message = createMessage(
                """
                        {"job_id":"%s","stage":"ANALYZING","message":"broken payload"}
                        """.formatted(jobId),
                7L,
                List.of(Map.of("reason", "rejected"))
        );

        given(agentService.markJobFailedFromDlq(eq(jobId), contains("rejected"))).willReturn(true);

        listener.handleAgentStatusQueueFailure(message, channel);

        verify(agentService).markJobFailedFromDlq(eq(jobId), contains("rejected"));
        verify(slackWebhookService).sendCriticalAlert(eq("Agent 상태 메시지 최종 실패"), contains("broken payload"), anyMap());
        verify(channel).basicAck(7L, false);
    }

    @Test
    @DisplayName("DLQ 처리 중 예외가 나면 메시지를 reject 한다")
    void handleAgentStatusQueueFailure_shouldReject_whenProcessingFails() throws Exception {
        UUID jobId = UUID.randomUUID();
        Message message = createMessage(
                """
                        {"job_id":"%s","stage":"FAILED","message":"fatal"}
                        """.formatted(jobId),
                9L,
                List.of(Map.of("reason", "rejected"))
        );

        doThrow(new RuntimeException("slack down"))
                .when(slackWebhookService)
                .sendCriticalAlert(eq("Agent 상태 메시지 최종 실패"), contains("fatal"), anyMap());

        listener.handleAgentStatusQueueFailure(message, channel);

        verify(channel).basicReject(9L, false);
    }

    private Message createMessage(String payload, long deliveryTag, List<Map<String, Object>> xDeath) {
        MessageProperties properties = new MessageProperties();
        properties.setDeliveryTag(deliveryTag);
        properties.setHeader("x-death", xDeath);
        return new Message(payload.getBytes(StandardCharsets.UTF_8), properties);
    }
}
