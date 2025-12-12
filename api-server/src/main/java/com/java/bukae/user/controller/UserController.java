package com.java.bukae.user.controller;

import com.java.bukae.user.dto.LoginRequest;
import com.java.bukae.user.dto.SignUpRequest;
import com.java.bukae.user.dto.TokenResponse;
import com.java.bukae.user.dto.UserResponse; // 회원가입 응답용 DTO
import com.java.bukae.user.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;

@Tag(name = "01. Auth API", description = "이메일 회원가입 및 로그인 (OAuth2 제외)")
@RestController
@RequestMapping("/api/v1/auth") // [변경] v1 버전 명시
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;

    @Operation(summary = "이메일 로그인", description = "이메일/비밀번호로 로그인하고 JWT(Access + Refresh)를 발급받습니다.")
    @ApiResponse(responseCode = "200", description = "로그인 성공", content = @Content(schema = @Schema(implementation = TokenResponse.class)))
    @ApiResponse(responseCode = "401", description = "비밀번호 불일치")
    @ApiResponse(responseCode = "404", description = "존재하지 않는 사용자")
    @PostMapping("/login")
    public ResponseEntity<TokenResponse> authenticateUser(@Valid @RequestBody LoginRequest loginRequest) {
        TokenResponse tokenResponse = userService.loginUser(loginRequest);
        return ResponseEntity.ok(tokenResponse);
    }

    @Operation(summary = "이메일 회원가입", description = "새로운 사용자를 등록합니다. (기본 권한: USER)")
    @ApiResponse(responseCode = "201", description = "회원가입 성공")
    @ApiResponse(responseCode = "409", description = "이미 존재하는 이메일")
    @PostMapping("/signup")
    public ResponseEntity<Void> registerUser(@Valid @RequestBody SignUpRequest signUpRequest) {
        // 1. 서비스 호출 (저장된 유저 정보 반환)
        UserResponse createdUser = userService.registerUser(signUpRequest);

        // 2. 생성된 리소스의 위치(URI) 생성 (UUID 기반)
        // 예: http://localhost:8080/api/v1/users/550e8400-e29b...
        URI location = ServletUriComponentsBuilder
                .fromCurrentContextPath().path("/api/v1/users/{id}")
                .buildAndExpand(createdUser.getId()) // UUID
                .toUri();

        // 3. 201 Created 응답 반환 (Header: Location 포함)
        return ResponseEntity.created(location).build();
    }
}