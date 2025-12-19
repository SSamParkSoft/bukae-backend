package com.java.bukae.user.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * [토큰 재발급 요청 DTO]
 * * <b>보안 가이드라인:</b>
 * 1. RTR(Refresh Token Rotation) 정책에 따라 사용된 토큰은 폐기되므로 요청 시마다 신규 토큰 전달 필요.
 * 2. 로그 파일에 토큰 평문 노출을 방지하기 위해 toString() 마스킹 처리 적용.
 */
@Schema(description = "액세스 토큰 재발급(Reissue) 요청을 위한 데이터 객체")
public record RefreshTokenRequest(

        @NotBlank(message = "Refresh Token은 필수 값입니다.")
        @Size(min = 10, message = "유효하지 않은 토큰 형식입니다.")
        @Schema(
                description = "이전에 발급받은 Refresh Token 원본",
                example = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIiwibmFtZSI6IkpvaG4gRG9lIiwiaWF0IjoxNTE2MjM5MDIyfQ.SflKxwRJSMeKKF2QT4fwpMeJf36POk6yJV_adQssw5c",
                requiredMode = Schema.RequiredMode.REQUIRED
        )
        String refreshToken
) {
        /**
         * [보안/품질 관리]
         * toString 재정의를 통해 로그 출력 시 보안 민감 정보(토큰)의 전체 노출을 차단합니다.
         * * @SuppressWarnings("NullableProblems")
         * : 부모 메서드의 @NotNull 계약 어노테이션이 없어서 발생하는 IDE 경고를 명시적으로 제거합니다.
         * : 외부 라이브러리 추가 없이 경고를 해결하는 현업 표준 방식입니다.
         */
        @Override
        @SuppressWarnings("NullableProblems")
        public String toString() {
                // 토큰이 null 이거나 비정상적으로 짧을 경우 안전하게 기본 메시지 반환
                if (refreshToken == null || refreshToken.length() < 10) {
                        return "RefreshTokenRequest[status=invalid]";
                }

                // 보안을 위해 토큰의 앞 10자리만 노출하고 나머지는 마스킹 처리
                return String.format("RefreshTokenRequest[token=%s...]", refreshToken.substring(0, 10));
        }
}