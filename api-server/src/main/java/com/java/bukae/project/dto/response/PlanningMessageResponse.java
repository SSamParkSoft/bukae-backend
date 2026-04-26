package com.java.bukae.project.dto.response;

import com.java.bukae.project.entity.PlanningMessage;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

@Schema(description = "Planning transcript message. 사용자 채팅과 workflow control message를 모두 포함할 수 있다.")
public record PlanningMessageResponse(
        @Schema(description = "Planning message UUID")
        UUID planningMessageId,
        @Schema(description = "메시지 역할", example = "user")
        String role,
        @Schema(description = "메시지 타입", example = "free_text")
        String messageType,
        @Schema(description = "메시지 본문")
        String content,
        @Schema(description = "메시지별 구조화 payload. slot_key, answer_source, event_type 등이 들어간다.")
        Map<String, Object> payload,
        @Schema(description = "메시지 생성 일시")
        LocalDateTime createdAt
) {

    public static PlanningMessageResponse from(PlanningMessage message) {
        return new PlanningMessageResponse(
                message.getPlanningMessageId(),
                message.getRole(),
                message.getMessageType(),
                message.getContent(),
                message.getPayload(),
                message.getCreatedAt()
        );
    }
}
