package com.java.bukae.user.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class SignUpRequest {
    @NotBlank
    @Email
    @Schema(description = "사용자 이메일", example = "newuser@example.com")
    private String email;

    @NotBlank
    @Size(min = 8, message = "비밀번호는 8자 이상이어야 합니다.")
    @Schema(description = "비밀번호 (8자 이상)", example = "password123!")
    private String password;

    @NotBlank
    @Schema(description = "사용자 이름(닉네임)", example = "부캐마스터")
    private String name;
}