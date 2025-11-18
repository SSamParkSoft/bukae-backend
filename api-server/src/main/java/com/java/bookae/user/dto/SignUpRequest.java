package com.java.bookae.user.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

/**
 * 사용자 회원가입 요청 데이터를 담는 DTO (Data Transfer Object) 클래스입니다.
 * 클라이언트로부터 이메일, 비밀번호, 이름을 받아 유효성 검사를 수행합니다.
 */
@Getter // Lombok을 사용하여 모든 필드에 대한 getter 메서드를 자동 생성합니다.
@Setter // Lombok을 사용하여 모든 필드에 대한 setter 메서드를 자동 생성합니다.
public class SignUpRequest {

    @NotBlank(message = "이메일은 필수 입력 값입니다.") // null, 빈 문자열, 공백만 있는 문자열을 허용하지 않습니다.
    @Size(max = 50, message = "이메일은 최대 50자까지 입력 가능합니다.") // 최대 길이를 50자로 제한합니다.
    @Email(message = "유효한 이메일 형식이 아닙니다.") // 이메일 형식의 유효성을 검사합니다.
    private String email; // 사용자 이메일

    @NotBlank(message = "비밀번호는 필수 입력 값입니다.") // null, 빈 문자열, 공백만 있는 문자열을 허용하지 않습니다.
    @Size(min = 6, max = 20, message = "비밀번호는 6자 이상 20자 이하로 입력해야 합니다.") // 최소 6자, 최대 20자로 제한합니다.
    private String password; // 사용자 비밀번호

    @NotBlank(message = "이름은 필수 입력 값입니다.") // null, 빈 문자열, 공백만 있는 문자열을 허용하지 않습니다.
    @Size(min = 2, max = 20, message = "이름은 2자 이상 20자 이하로 입력해야 합니다.") // 최소 2자, 최대 20자로 제한합니다.
    private String name; // 사용자 이름
}
