package com.java.bukae.studio.producer;

import com.java.bukae.studio.dto.AutoCreateJobRequest;
import com.java.bukae.studio.dto.StudioJobRequest;
import com.java.bukae.studio.dto.encoding.request.VideoEncodingRequestDto;
import com.java.bukae.studio.entity.StudioJob;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * [스튜디오 메시지 프로듀서]
 * <p>
 * 영상 생성 작업을 RabbitMQ로 발행하여 비동기 처리를 위임합니다.
 * Celery 프로토콜 호환 메시지 포맷을 사용합니다.
 * </p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StudioMessageProducer {

    private final RabbitTemplate rabbitTemplate;

    @Value("${rabbitmq.exchange.name}")
    private String exchangeName;

    @Value("${rabbitmq.routing.key.auto_create_video_from_data}")
    private String autoCreateRoutingKey;

    public void sendJobRequest(StudioJob job, StudioJobRequest request) {
        if (request instanceof AutoCreateJobRequest autoReq) {
            sendAutoCreateVideoMessage(job, autoReq);
        } else {
            log.warn("지원하지 않는 작업 타입 메시지 요청: {}", request.getClass().getSimpleName());
        }
    }

    private void sendAutoCreateVideoMessage(StudioJob job, AutoCreateJobRequest request) {
        VideoEncodingRequestDto payload = request.getEncodingRequest().toBuilder()
                .videoId(job.getId())
                .build();

        // Celery Protocol
        List<Object> celeryBody = List.of(List.of(payload), Map.of(), Map.of());

        rabbitTemplate.convertAndSend(exchangeName, autoCreateRoutingKey, celeryBody, message -> {
            message.getMessageProperties().setHeader("task", "tasks.process_video");
            message.getMessageProperties().setHeader("id", job.getId().toString());
            message.getMessageProperties().setContentType("application/json");
            message.getMessageProperties().setContentEncoding("utf-8");
            return message;
        });

        log.info("🚀 [MQ] 전송 완료 - JobID: {}", job.getId());
    }
}