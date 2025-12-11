package com.java.bukae.email.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "이메일 API 공통 응답 DTO")
public record EmailResponse(
        @Schema(description = "응답 메시지", example = "인증 코드가 발송되었습니다.")
        String message
) {
    public static EmailResponse of(String message) {
        return new EmailResponse(message);
    }
}