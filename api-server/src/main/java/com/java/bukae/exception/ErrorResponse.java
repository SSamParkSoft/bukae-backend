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

    @Schema(description = "에러 상세 메시지", example = "입력값이 올바르지 않습니다.")
    private String message;

    @Schema(description = "요청 경로", example = "/api/email/verify")
    private String path;

    // [추가] 유효성 검사 실패 시 필드별 에러 메시지를 담을 공간
    // 값이 없으면 JSON 응답에서 아예 빠지도록 설정 (깔끔함)
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @Schema(description = "유효성 검사 실패 상세 내역 (필드명: 메시지)", example = "{\"email\": \"형식이 올바르지 않습니다.\"}")
    private Map<String, String> validationErrors;

    // 생성자 오버로딩 (기존 코드 호환용)
    public ErrorResponse(LocalDateTime timestamp, int status, String error, String message, String path) {
        this.timestamp = timestamp;
        this.status = status;
        this.error = error;
        this.message = message;
        this.path = path;
    }
}