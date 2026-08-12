package com.java.bukae.user.controller;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.security.csrf.RefreshOriginValidator;
import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.security.util.CookieUtils;
import com.java.bukae.user.controller.docs.AuthControllerDocs;
import com.java.bukae.user.dto.auth.LoginRequest;
import com.java.bukae.user.dto.auth.TokenReissueResult;
import com.java.bukae.user.dto.auth.TokenResponse;
import com.java.bukae.user.service.auth.AuthService;
import com.java.bukae.user.service.auth.TestLoginService;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RequestBody;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Slf4j
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController implements AuthControllerDocs {

    private final AuthService authService;
    private final TestLoginService testLoginService;
    private final RefreshOriginValidator refreshOriginValidator;

    @Override
    @PostMapping("/login")
    public ResponseEntity<TokenResponse> login(
            @Valid @RequestBody LoginRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse response) {
        TokenReissueResult result = testLoginService.login(request, httpRequest);
        CookieUtils.addCookie(httpRequest, response, "refresh_token", result.refreshToken(),
                result.refreshExpiresIn());
        return ResponseEntity.ok(result.toTokenResponse());
    }

    @Override
    @PostMapping("/refresh")
    public ResponseEntity<TokenResponse> refreshToken(HttpServletRequest request, HttpServletResponse response) {
        log.info("[API] 토큰 재발급 요청 시작");

        String refreshToken = CookieUtils.getCookie(request, "refresh_token")
                .map(Cookie::getValue)
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN));

        // Refresh is cookie-authenticated; validate the browser origin before rotating server-side session state.
        refreshOriginValidator.validate(request);

        TokenReissueResult tokenReissueResult = authService.reissue(refreshToken, request);
        CookieUtils.addCookie(request, response, "refresh_token", tokenReissueResult.refreshToken(),
                tokenReissueResult.refreshExpiresIn());

        return ResponseEntity.ok(tokenReissueResult.toTokenResponse());
    }

    @Override
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            @AuthenticationPrincipal UserPrincipal principal,
            HttpServletRequest request, // ✅ 쿠키 조회를 위해 추가
            HttpServletResponse response) {
        log.info("[API] 로그아웃 요청 - User: {}", principal.getEmail());
        authService.logout(principal.getId());
        CookieUtils.deleteCookie(request, response, "refresh_token");

        return ResponseEntity.noContent().build();
    }
}
