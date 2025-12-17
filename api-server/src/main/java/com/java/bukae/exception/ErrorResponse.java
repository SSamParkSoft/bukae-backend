package com.java.bukae.exception;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "API 공통 에러 응답 객체")
public class ErrorResponse {

    @Schema(description = "에러 발생 시간", example = "2025-12-09T10:15:30")
    private LocalDateTime timestamp;

    @Schema(description = "HTTP 상태 코드", example = "400")
    private int status;

    @Schema(description = "에러 코드명", example = "Bad Request")
    private String error;

    @Schema(description = "에러 메시지", example = "입력값이 올바르지 않습니다.")
    private String message;

    @Schema(description = "요청 경로", example = "/api/v1/studio/jobs")
    private String path;

    @Schema(description = "로그 추적용 ID", example = "550e8400-e29b-41d4-a716-446655440000")
    private String traceId; // [추가]

    // 값이 비어있으면 JSON 응답에서 제외 (유효성 검사 실패 시에만 포함됨)
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @Schema(description = "유효성 검사 실패 상세 내역", example = "{\"email\": \"형식이 올바르지 않습니다.\"}")
    private Map<String, String> validationErrors;
}