package com.java.bukae.project.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(description = "Planning 옵션 새로고침 요청")
public record RequestPlanningRefreshRequest(
        @NotBlank(message = "refresh_mode는 필수입니다.")
        @Size(max = 50, message = "refresh_mode는 50자를 초과할 수 없습니다.")
        @Schema(description = "새로고침 모드", example = "more_options")
        String refreshMode
) {
}
