package com.java.bukae.user.controller;

import com.java.bukae.user.controller.docs.AuthControllerDocs;
import com.java.bukae.user.dto.RefreshTokenRequest;
import com.java.bukae.user.dto.TokenResponse;
import com.java.bukae.user.service.AuthService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Slf4j
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController implements AuthControllerDocs {

    private final AuthService authService;

    @Override
    @PostMapping("/refresh")
    public ResponseEntity<TokenResponse> refreshToken(@Valid @RequestBody RefreshTokenRequest request) {
        log.info("🔑 [API] 토큰 재발급 요청 수신");
        TokenResponse tokenResponse = authService.reissue(request.getRefreshToken());
        return ResponseEntity.ok(tokenResponse);
    }
}