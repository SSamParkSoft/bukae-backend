package com.java.bookae.user.controller;

import com.java.bookae.user.dto.LoginRequest;
import com.java.bookae.user.dto.SignUpRequest;
import com.java.bookae.user.dto.TokenResponse;
import com.java.bookae.user.entity.User;
import com.java.bookae.user.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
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

/**
 * 사용자 인증 및 회원가입 관련 API 엔드포인트를 제공하는 컨트롤러입니다.
 * 클라이언트의 로그인 및 회원가입 요청을 처리합니다.
 */
@Tag(name = "User Authentication API", description = "사용자 회원가입 및 로그인을 위한 API")
@RestController // RESTful 웹 서비스 컨트롤러임을 나타냅니다.
@RequestMapping("/api/auth") // 이 컨트롤러의 모든 핸들러 메서드는 "/api/auth" 경로로 시작합니다.
@RequiredArgsConstructor // final 필드에 대한 생성자를 자동으로 생성합니다.
public class UserController {

    private final UserService userService; // 사용자 관련 비즈니스 로직 처리를 위한 서비스 주입

    /**
     * 사용자 로그인을 처리하고, 성공 시 JWT 토큰을 반환합니다.
     * @param loginRequest 로그인 요청 DTO (이메일, 비밀번호)
     * @return 성공 시 Access Token과 Refresh Token을 포함하는 ResponseEntity
     */
    @Operation(summary = "사용자 로그인", description = "이메일과 비밀번호를 사용하여 로그인하고, 성공 시 JWT 토큰을 발급합니다.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "로그인 성공", content = @Content(schema = @Schema(implementation = TokenResponse.class))),
            @ApiResponse(responseCode = "400", description = "잘못된 요청 형식", content = @Content(schema = @Schema(implementation = Error.class))),
            @ApiResponse(responseCode = "401", description = "인증 실패 (비밀번호 오류 등)", content = @Content(schema = @Schema(implementation = Error.class)))
    })
    @PostMapping("/login") // HTTP POST 요청을 "/api/auth/login" 경로로 매핑합니다.
    public ResponseEntity<?> authenticateUser(@Valid @RequestBody LoginRequest loginRequest) {
        // UserService를 통해 로그인 로직을 수행하고 토큰 응답을 받습니다.
        TokenResponse tokenResponse = userService.loginUser(loginRequest);
        // 성공적으로 토큰을 발급받았으므로 200 OK 응답과 함께 토큰을 반환합니다.
        return ResponseEntity.ok(tokenResponse);
    }

    /**
     * 새로운 사용자를 등록합니다.
     * @param signUpRequest 회원가입 요청 DTO (이메일, 비밀번호, 이름)
     * @return 성공 시 사용자 등록 메시지를 포함하는 ResponseEntity
     */
    @Operation(summary = "신규 사용자 회원가입", description = "새로운 사용자를 시스템에 등록합니다.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "201", description = "회원가입 성공"),
            @ApiResponse(responseCode = "400", description = "잘못된 요청 형식 또는 이미 존재하는 이메일", content = @Content(schema = @Schema(implementation = Error.class)))
    })
    @PostMapping("/signup") // HTTP POST 요청을 "/api/auth/signup" 경로로 매핑합니다.
    public ResponseEntity<?> registerUser(@Valid @RequestBody SignUpRequest signUpRequest) {
        // UserService를 통해 사용자 등록 로직을 수행합니다.
        User result = userService.registerUser(signUpRequest);

        // 등록된 사용자의 URI를 생성하여 응답 헤더에 Location으로 포함시킵니다.
        URI location = ServletUriComponentsBuilder
                .fromCurrentContextPath().path("/api/users/{username}")
                .buildAndExpand(result.getUsername()).toUri();

        // 201 Created 응답과 함께 성공 메시지를 반환합니다.
        return ResponseEntity.created(location).body("User registered successfully");
    }
}
