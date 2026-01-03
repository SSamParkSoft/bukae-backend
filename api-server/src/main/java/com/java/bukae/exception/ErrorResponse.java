package com.java.bukae.exception;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * [API 공통 에러 응답 객체]
 * <p>
 * 성공 응답과 포맷을 구분하여, 클라이언트(프론트엔드)가 에러 상황을 일관되게 핸들링할 수 있도록 돕습니다.
 * </p>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_EMPTY)
@Schema(description = "API 공통 에러 응답 객체 (표준 포맷)")
public class ErrorResponse {

    @Schema(description = "에러 발생 일시", example = "2025-12-17 14:30:00")
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd HH:mm:ss", timezone = "Asia/Seoul")
    private LocalDateTime timestamp;

    @Schema(description = "HTTP 상태 코드", example = "400")
    private int status;

    @Schema(description = "비즈니스 에러 코드 (클라이언트 핸들링용)", example = "C001")
    private String code;

    @Schema(description = "에러 분류 (Reason Phrase)", example = "Bad Request")
    private String error;

    @Schema(description = "상세 에러 메시지 (사용자 노출 가능)", example = "입력하신 이메일 형식이 올바르지 않습니다.")
    private String message;

    @Schema(description = "요청 URL 경로", example = "/api/v1/auth/login")
    private String path;

    @Schema(description = "로그 추적용 Trace ID (CS 문의 시 활용)", example = "a1b2c3d4")
    private String traceId;

    @Schema(description = "유효성 검사 실패 필드 상세 (Validation Error 시에만 포함)", example = "{\"email\": \"이메일 형식이 아닙니다.\"}")
    private Map<String, String> validationErrors;

    public static ErrorResponse of(ErrorCode errorCode) {
        return ErrorResponse.builder()
                .timestamp(LocalDateTime.now())
                .status(errorCode.getStatus().value())
                .code(errorCode.getCode())
                .error(errorCode.getStatus().getReasonPhrase())
                .message(errorCode.getMessage())
                .build();
    }
}