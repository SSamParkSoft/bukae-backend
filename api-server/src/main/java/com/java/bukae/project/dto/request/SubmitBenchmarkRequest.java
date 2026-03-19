package com.java.bukae.project.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

@Schema(description = "벤치마크 URL 제출 요청")
public record SubmitBenchmarkRequest(
        @NotBlank(message = "벤치마크 URL은 필수입니다.")
        @Schema(description = "벤치마크 원본 URL", example = "https://www.youtube.com/shorts/abcd1234")
        String sourceUrl,

        @Size(max = 20, message = "참고 포인트는 최대 20개까지 전달할 수 있습니다.")
        @Schema(description = "초기 참고 포인트 목록", example = "[\"hook\", \"subtitle_style\"]")
        List<String> requestedReferencePoints
) {
}
