package com.java.bukae.project.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.Map;

@Schema(description = "Planning 메시지 제출 요청")
public record SubmitPlanningMessageRequest(
        @NotBlank(message = "메시지는 필수입니다.")
        @Size(max = 2000, message = "메시지는 2000자를 초과할 수 없습니다.")
        @Schema(description = "planning 사용자 메시지", example = "CTA를 좀 더 직접적으로 바꿔줘")
        String message,

        @NotBlank(message = "message_type은 필수입니다.")
        @Size(max = 50, message = "message_type은 50자를 초과할 수 없습니다.")
        @Schema(description = "메시지 타입", example = "free_text")
        String messageType,

        @Schema(description = "구조화된 planning 답변 메타데이터")
        Map<String, Object> payload
) {
    public SubmitPlanningMessageRequest(String message, String messageType) {
        this(message, messageType, Map.of());
    }
}
