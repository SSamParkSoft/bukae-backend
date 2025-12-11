package com.java.bukae.email.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 이메일 인증 코드 확인 요청 DTO
 */
@Schema(description = "인증 코드 검증 요청")
public record EmailVerifyRequest(

        @Schema(description = "인증할 이메일 주소", example = "user@example.com")
        @NotBlank(message = "이메일은 필수 입력 값입니다.")
        @Email(message = "유효한 이메일 형식이 아닙니다.")
        String email,

        @Schema(description = "전송받은 6자리 인증 코드", example = "123456")
        @NotBlank(message = "인증 코드는 필수 입력 값입니다.")
        @Size(min = 6, max = 6, message = "인증 코드는 6자리여야 합니다.")
        String code
) {
}