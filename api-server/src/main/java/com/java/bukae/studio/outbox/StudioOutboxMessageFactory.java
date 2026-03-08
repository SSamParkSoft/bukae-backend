package com.java.bukae.studio.outbox;

import com.java.bukae.common.outbox.model.OutboxMessageCommand;
import com.java.bukae.studio.dto.encoding.request.VideoEncodingRequestDto;
import com.java.bukae.studio.entity.StudioJob;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * [스튜디오 Outbox 메시지 팩토리]
 * <p>
 * StudioJob을 worker enqueue용 outbox 메시지 형태로 변환합니다.
 * </p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StudioOutboxMessageFactory {

    @Value("${rabbitmq.exchange.name}")
    private String exchangeName;

    @Value("${rabbitmq.work.routing.key}")
    private String autoCreateRoutingKey;

    public OutboxMessageCommand buildJobRequest(StudioJob job) {
        String taskName = resolveTaskName(job);
        VideoEncodingRequestDto payload = Objects.requireNonNull(job.getRequestPayload(),
                "Studio job request payload must not be null");

        VideoEncodingRequestDto finalPayload = payload.toBuilder()
                .videoId(job.getId())
                .build();

        List<Object> celeryBody = List.of(List.of(finalPayload), Map.of(), Map.of());

        log.info("📦 [STUDIO-OUTBOX] 작업 발행 메시지 생성 - Task: {}, JobID: {}", taskName, job.getId());
        return new OutboxMessageCommand(
                exchangeName,
                autoCreateRoutingKey,
                celeryBody,
                Map.of(
                        "task", taskName,
                        "id", job.getId().toString(),
                        "contentType", "application/json",
                        "contentEncoding", "utf-8"));
    }

    private String resolveTaskName(StudioJob job) {
        return switch (job.getJobType()) {
            case AUTO_CREATE_VIDEO_FROM_DATA -> "tasks.process_auto_video";
            case USER_EDIT_VIDEO -> "tasks.process_user_video";
        };
    }
}
