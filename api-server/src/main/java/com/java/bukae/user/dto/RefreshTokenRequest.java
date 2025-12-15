package com.java.bukae.user.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
@Schema(description = "토큰 재발급 요청 DTO")
public class RefreshTokenRequest {

    @NotBlank(message = "Refresh Token은 필수입니다.")
    @Schema(
            description = "이전에 발급받은 Refresh Token (Bearer 제외)",
            example = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJ...",
            requiredMode = Schema.RequiredMode.REQUIRED
    )
    private String refreshToken;
}