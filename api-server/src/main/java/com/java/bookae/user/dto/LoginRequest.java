package com.java.bookae.user.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.Setter;

/**
 * 사용자 로그인 요청 데이터를 담는 DTO (Data Transfer Object) 클래스입니다.
 * 클라이언트로부터 이메일과 비밀번호를 받아 유효성 검사를 수행합니다.
 */
@Getter // Lombok을 사용하여 모든 필드에 대한 getter 메서드를 자동 생성합니다.
@Setter // Lombok을 사용하여 모든 필드에 대한 setter 메서드를 자동 생성합니다.
public class LoginRequest {

    @NotBlank(message = "이메일은 필수 입력 값입니다.") // null, 빈 문자열, 공백만 있는 문자열을 허용하지 않습니다.
    @Email(message = "유효한 이메일 형식이 아닙니다.") // 이메일 형식의 유효성을 검사합니다.
    private String email; // 사용자 이메일

    @NotBlank(message = "비밀번호는 필수 입력 값입니다.") // null, 빈 문자열, 공백만 있는 문자열을 허용하지 않습니다.
    private String password; // 사용자 비밀번호
}
