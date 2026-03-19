package com.java.bukae.project.dto.response;

import com.java.bukae.project.entity.PlanningMessage;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

public record PlanningMessageResponse(
        UUID planningMessageId,
        String role,
        String messageType,
        String content,
        Map<String, Object> payload,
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
