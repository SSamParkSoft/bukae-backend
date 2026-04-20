package com.java.bukae.project.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

@Schema(description = "벤치마크 URL 제출 요청")
public record SubmitBenchmarkRequest(
        @NotBlank(message = "벤치마크 URL은 필수입니다.")
        @Schema(description = "벤치마크 원본 URL", example = "https://www.youtube.com/shorts/abcd1234")
        String sourceUrl
) {
}
