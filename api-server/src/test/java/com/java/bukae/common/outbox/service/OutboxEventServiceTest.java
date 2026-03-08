package com.java.bukae.common.outbox.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.common.outbox.entity.OutboxEvent;
import com.java.bukae.common.outbox.entity.OutboxStatus;
import com.java.bukae.common.outbox.model.OutboxMessageCommand;
import com.java.bukae.common.outbox.repository.OutboxEventRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class OutboxEventServiceTest {

    @Mock
    private OutboxEventRepository outboxEventRepository;

    private OutboxEventService outboxEventService;

    @BeforeEach
    void setUp() {
        outboxEventService = new OutboxEventService(outboxEventRepository, new ObjectMapper());
    }

    @Test
    @DisplayName("enqueue는 payload와 headers를 직렬화한 PENDING outbox event를 저장한다")
    void enqueue_savesSerializedPendingOutboxEvent() {
        OutboxMessageCommand command = new OutboxMessageCommand(
                "studio.exchange",
                "studio.work.create",
                List.of(List.of(Map.of("videoId", "job-1")), Map.of(), Map.of()),
                Map.of("task", "tasks.process_auto_video", "id", "job-1"));

        given(outboxEventRepository.save(any(OutboxEvent.class)))
                .willAnswer(invocation -> invocation.getArgument(0, OutboxEvent.class));

        OutboxEvent saved = outboxEventService.enqueue(
                "STUDIO_JOB",
                "job-1",
                "STUDIO_JOB_CREATED",
                command);

        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository).save(captor.capture());

        OutboxEvent captured = captor.getValue();
        assertThat(saved.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(captured.getAggregateType()).isEqualTo("STUDIO_JOB");
        assertThat(captured.getAggregateId()).isEqualTo("job-1");
        assertThat(captured.getEventType()).isEqualTo("STUDIO_JOB_CREATED");
        assertThat(captured.getExchangeName()).isEqualTo("studio.exchange");
        assertThat(captured.getRoutingKey()).isEqualTo("studio.work.create");
        assertThat(captured.getPayload()).contains("videoId");
        assertThat(captured.getHeaders()).contains("tasks.process_auto_video");
        assertThat(captured.getAvailableAt()).isNotNull();
    }
}
