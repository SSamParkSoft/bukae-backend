package com.java.bukae.studio.producer;

import com.java.bukae.studio.dto.job.AutoCreateJobRequest;
import com.java.bukae.studio.dto.job.UserEditJobRequest;
import com.java.bukae.studio.dto.encoding.request.VideoEncodingRequestDto;
import com.java.bukae.studio.entity.StudioJob;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.core.MessagePostProcessor;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class StudioMessageProducerTest {

    @Mock
    private RabbitTemplate rabbitTemplate;

    private StudioMessageProducer studioMessageProducer;

    private final String exchangeName = "test-exchange";
    private final String routingKey = "test-routing-key";

    @BeforeEach
    void setUp() {
        studioMessageProducer = new StudioMessageProducer(rabbitTemplate);
        ReflectionTestUtils.setField(studioMessageProducer, "exchangeName", exchangeName);
        ReflectionTestUtils.setField(studioMessageProducer, "autoCreateRoutingKey", routingKey);
    }

    @Test
    @DisplayName("AutoCreateJobRequest가 주어지면 Celery 호환 메시지가 발행된다")
    void sendJobRequest_AutoCreate() {
        // given
        UUID jobId = UUID.randomUUID();
        StudioJob job = StudioJob.builder().id(jobId).build();

        VideoEncodingRequestDto encodingRequest = VideoEncodingRequestDto.builder().build();
        AutoCreateJobRequest request = new AutoCreateJobRequest();
        request.setEncodingRequest(encodingRequest);

        // when
        studioMessageProducer.sendJobRequest(job, request);

        // then
        ArgumentCaptor<Object> messageCaptor = ArgumentCaptor.forClass(Object.class);
        verify(rabbitTemplate).convertAndSend(
                eq(exchangeName),
                eq(routingKey),
                messageCaptor.capture(),
                org.mockito.ArgumentMatchers.<MessagePostProcessor>any());

        Object capturedMessage = messageCaptor.getValue();
        assertThat(capturedMessage).isInstanceOf(List.class);
        List<?> celeryBody = (List<?>) capturedMessage;
        assertThat(celeryBody).hasSize(3); // [args, kwargs, embed]
    }

    @Test
    @DisplayName("UserEditJobRequest가 주어지면 동일한 로직으로 메시지가 발행된다")
    void sendJobRequest_UserEdit() {
        // given
        UUID jobId = UUID.randomUUID();
        StudioJob job = StudioJob.builder().id(jobId).build();

        VideoEncodingRequestDto encodingRequest = VideoEncodingRequestDto.builder().build();
        UserEditJobRequest request = new UserEditJobRequest();
        request.setEncodingRequest(encodingRequest);

        // when
        studioMessageProducer.sendJobRequest(job, request);

        // then
        ArgumentCaptor<Object> messageCaptor = ArgumentCaptor.forClass(Object.class);
        verify(rabbitTemplate).convertAndSend(
                eq(exchangeName),
                eq(routingKey), // 동일 큐 사용 확인
                messageCaptor.capture(),
                org.mockito.ArgumentMatchers.<MessagePostProcessor>any());

        Object capturedMessage = messageCaptor.getValue();
        assertThat(capturedMessage).isInstanceOf(List.class);
    }
}
