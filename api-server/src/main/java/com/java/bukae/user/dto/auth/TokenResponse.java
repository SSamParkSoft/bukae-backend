package com.java.bukae.user.dto.auth;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

@Builder
@Schema(description = "JWT 인증 토큰 응답")
public record TokenResponse(
                @Schema(description = "Access Token", example = "eyJhb...") String accessToken,

                @Schema(description = "Access Token 만료 시간 (초)", example = "1800") long accessExpiresIn,

                @Schema(description = "토큰 타입", example = "Bearer") String tokenType) {
        /**
         * [Static Factory Method]
         * record 내부에도 static 메서드를 정의할 수 있습니다.
         */
        public static TokenResponse of(String accessToken, long accessExpiresIn) {
                return TokenResponse.builder()
                                .accessToken(accessToken)
                                .accessExpiresIn(accessExpiresIn)
                                .tokenType("Bearer") // 기본값 직접 주입
                                .build();
        }
}
