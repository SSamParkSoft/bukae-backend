package com.java.bukae.project.dto.response;

import com.java.bukae.project.entity.ProjectEvent;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;
import java.util.Map;

@Schema(description = "Project 타임라인 이벤트 응답")
public record ProjectTimelineEventResponse(
        Long projectEventId,
        String eventType,
        String eventSummary,
        Map<String, Object> payload,
        LocalDateTime createdAt
) {

    public static ProjectTimelineEventResponse from(ProjectEvent event) {
        return new ProjectTimelineEventResponse(
                event.getProjectEventId(),
                event.getEventType().name(),
                event.getEventSummary(),
                event.getPayload(),
                event.getCreatedAt()
        );
    }
}
