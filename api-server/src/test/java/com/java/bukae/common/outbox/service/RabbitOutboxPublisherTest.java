package com.java.bukae.common.outbox.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.common.notification.SlackWebhookService;
import com.java.bukae.common.outbox.entity.OutboxEvent;
import com.java.bukae.common.outbox.entity.OutboxStatus;
import com.java.bukae.common.outbox.repository.OutboxEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.core.MessagePostProcessor;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class RabbitOutboxPublisherTest {

    @Mock
    private OutboxEventRepository outboxEventRepository;

    @Mock
    private RabbitTemplate rabbitTemplate;

    @Mock
    private SlackWebhookService slackWebhookService;

    private RabbitOutboxPublisher publisher;

    @BeforeEach
    void setUp() {
        publisher = new RabbitOutboxPublisher(
                outboxEventRepository,
                rabbitTemplate,
                new ObjectMapper(),
                slackWebhookService);
        ReflectionTestUtils.setField(publisher, "batchSize", 10);
        ReflectionTestUtils.setField(publisher, "maxAttempts", 3);
        ReflectionTestUtils.setField(publisher, "retryDelayMs", 1000L);
    }

    @Test
    @DisplayName("publishNextBatch는 발행 성공 시 outbox를 PUBLISHED로 마킹한다")
    void publishNextBatch_marksPublishedOnSuccess() throws Exception {
        OutboxEvent event = createPendingEvent();
        given(outboxEventRepository.findPublishableEvents(eq(OutboxStatus.PENDING), any(LocalDateTime.class),
                any(Pageable.class)))
                .willReturn(List.of(event));

        int processed = publisher.publishNextBatch();

        assertThat(processed).isEqualTo(1);
        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PUBLISHED);
        assertThat(event.getPublishedAt()).isNotNull();

        ArgumentCaptor<Object> payloadCaptor = ArgumentCaptor.forClass(Object.class);
        verify(rabbitTemplate).convertAndSend(
                eq("studio.exchange"),
                eq("studio.work.create"),
                payloadCaptor.capture(),
                any(MessagePostProcessor.class));
        assertThat(payloadCaptor.getValue()).isInstanceOf(List.class);
        verify(slackWebhookService, never()).sendCriticalAlert(any(), any(), any());
    }

    @Test
    @DisplayName("publishNextBatch는 발행 실패 시 재시도를 위해 PENDING 상태를 유지한다")
    void publishNextBatch_keepsPendingWhenRetryableFailureOccurs() {
        OutboxEvent event = createPendingEvent();
        given(outboxEventRepository.findPublishableEvents(eq(OutboxStatus.PENDING), any(LocalDateTime.class),
                any(Pageable.class)))
                .willReturn(List.of(event));
        doThrow(new RuntimeException("broker down"))
                .when(rabbitTemplate)
                .convertAndSend(any(String.class), any(String.class), any(), any(MessagePostProcessor.class));

        publisher.publishNextBatch();

        assertThat(event.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(event.getAttemptCount()).isEqualTo(1);
        assertThat(event.getAvailableAt()).isAfter(LocalDateTime.now().minusSeconds(1));
        verify(slackWebhookService, never()).sendCriticalAlert(any(), any(), any());
    }

    @Test
    @DisplayName("publishNextBatch는 최대 재시도 초과 시 outbox를 FAILED로 마킹하고 Slack 알림을 보낸다")
    void publishNextBatch_marksFailedAndAlertsWhenAttemptsExhausted() {
        OutboxEvent event = OutboxEvent.builder()
                .id(UUID.randomUUID())
                .aggregateType("STUDIO_JOB")
                .aggregateId(UUID.randomUUID().toString())
                .eventType("STUDIO_JOB_CREATED")
                .exchangeName("studio.exchange")
                .routingKey("studio.work.create")
                .payload("[[],{},{}]")
                .headers("{\"task\":\"tasks.process_auto_video\",\"id\":\"job-id\"}")
                .status(OutboxStatus.PENDING)
                .attemptCount(2)
                .availableAt(LocalDateTime.now().minusSeconds(1))
                .build();

        given(outboxEventRepository.findPublishableEvents(eq(OutboxStatus.PENDING), any(LocalDateTime.class),
                any(Pageable.class)))
                .willReturn(List.of(event));
        doThrow(new RuntimeException("broker down"))
                .when(rabbitTemplate)
                .convertAndSend(any(String.class), any(String.class), any(), any(MessagePostProcessor.class));

        publisher.publishNextBatch();

        assertThat(event.getStatus()).isEqualTo(OutboxStatus.FAILED);
        assertThat(event.getAttemptCount()).isEqualTo(3);
        verify(slackWebhookService).sendCriticalAlert(any(), any(), any());
    }

    private OutboxEvent createPendingEvent() {
        return OutboxEvent.builder()
                .id(UUID.randomUUID())
                .aggregateType("STUDIO_JOB")
                .aggregateId(UUID.randomUUID().toString())
                .eventType("STUDIO_JOB_CREATED")
                .exchangeName("studio.exchange")
                .routingKey("studio.work.create")
                .payload("[[{\"foo\":\"bar\"}],{},{}]")
                .headers("{\"task\":\"tasks.process_auto_video\",\"id\":\"job-id\",\"contentType\":\"application/json\",\"contentEncoding\":\"utf-8\"}")
                .status(OutboxStatus.PENDING)
                .attemptCount(0)
                .availableAt(LocalDateTime.now().minusSeconds(1))
                .build();
    }
}
