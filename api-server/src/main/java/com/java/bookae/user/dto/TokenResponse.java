package com.java.bookae.user.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.Setter;

/**
 * 사용자 로그인 성공 시 발급되는 JWT 토큰 정보를 담는 DTO (Data Transfer Object) 클래스입니다.
 * Access Token과 Refresh Token을 클라이언트에게 전달하는 데 사용됩니다.
 */
@Getter // Lombok을 사용하여 모든 필드에 대한 getter 메서드를 자동 생성합니다.
@Setter // Lombok을 사용하여 모든 필드에 대한 setter 메서드를 자동 생성합니다.
@AllArgsConstructor // Lombok을 사용하여 모든 필드를 인자로 받는 생성자를 자동 생성합니다.
public class TokenResponse {
    private String accessToken; // 실제 리소스 접근에 사용되는 토큰
    private String refreshToken; // Access Token 만료 시 재발급에 사용되는 토큰
}
