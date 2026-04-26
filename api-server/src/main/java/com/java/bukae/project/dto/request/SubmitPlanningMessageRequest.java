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
        @Schema(description = "메시지 타입. 지원 값: slot_answer, planning_workspace_entered, free_text, revision_note, finalize_planning", example = "free_text")
        String messageType,

        @Schema(description = """
                구조화된 planning 답변 메타데이터.
                - PT1 slot_answer: answer_source=planning_pt1, question_id, slot_key, selected_option_* 또는 field_values
                - PT2 workspace entered: event_type=planning_workspace_entered, planning_session_id, answered_question_ids, answered_count
                - PT2 answer: event_type=pt2_answer, answer_source=planning_pt2, planning_session_id, question_id, slot_key
                - finalize_planning: event_type=finalize_planning, planning_session_id
                """, example = """
                {
                  "event_type": "pt2_answer",
                  "answer_source": "planning_pt2",
                  "planning_session_id": "550e8400-e29b-41d4-a716-446655440000",
                  "question_id": "q_proof_source",
                  "slot_key": "proof_source"
                }
                """)
        Map<String, Object> payload
) {
    public SubmitPlanningMessageRequest(String message, String messageType) {
        this(message, messageType, Map.of());
    }
}
