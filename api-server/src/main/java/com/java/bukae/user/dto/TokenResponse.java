package com.java.bukae.user.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;

@Data
@Builder
@AllArgsConstructor
@Schema(description = "JWT 토큰 발급(재발급) 응답 DTO")
public class TokenResponse {

    @Schema(description = "새로 발급된 Access Token (유효기간 짧음)", example = "eyJhbGciOiJIUzI1NiJ9...")
    private String accessToken;

    @Schema(description = "새로 발급된 Refresh Token (RTR 적용 시 변경될 수 있음)", example = "dGhpcyBpcyBhIHJlZnJlc2ggdG9rZW4...")
    private String refreshToken;

    @Schema(description = "토큰 타입 (Authorization 헤더 접두사)", example = "Bearer")
    private String tokenType; // "Bearer"

    // 편의 생성자
    public static TokenResponse of(String accessToken, String refreshToken) {
        return TokenResponse.builder()
                .accessToken(accessToken)
                .refreshToken(refreshToken)
                .tokenType("Bearer")
                .build();
    }
}