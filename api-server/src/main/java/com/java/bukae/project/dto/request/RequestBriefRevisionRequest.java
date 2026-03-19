package com.java.bukae.project.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(description = "브리프 수정 요청")
public record RequestBriefRevisionRequest(
        @NotBlank(message = "revision_note는 필수입니다.")
        @Size(max = 2000, message = "revision_note는 2000자를 초과할 수 없습니다.")
        @Schema(description = "수정 요청 메모", example = "CTA를 더 직접적으로 바꿔줘")
        String revisionNote
) {
}
