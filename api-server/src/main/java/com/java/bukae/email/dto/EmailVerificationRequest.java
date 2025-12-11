package com.java.bukae.email.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

/**
 * 이메일 인증 코드 발송 요청 DTO
 */
@Schema(description = "인증 코드 발송 요청")
public record EmailVerificationRequest(
        
        @Schema(description = "인증할 이메일 주소", example = "user@example.com")
        @NotBlank(message = "이메일은 필수 입력 값입니다.")
        @Email(message = "유효한 이메일 형식이 아닙니다.")
        String email
) {
}