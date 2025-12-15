package com.java.bukae.security.handler;

import com.java.bukae.security.jwt.JwtTokenProvider;
import com.java.bukae.security.principal.UserPrincipal;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationSuccessHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;

@Slf4j
@Component
@RequiredArgsConstructor
public class OAuth2SuccessHandler extends SimpleUrlAuthenticationSuccessHandler {

    private final JwtTokenProvider jwtTokenProvider;

    @Value("${app.oauth2.authorized-redirect-uri}")
    private String redirectUri; // application.yml 에서 관리 (ex: http://localhost:3000/oauth/callback)

    @Value("${app.jwt.refresh-token-expiration-ms}")
    private int refreshTokenExpirationMs;

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response, Authentication authentication) throws IOException {

        if (response.isCommitted()) {
            log.debug("응답이 이미 커밋되어 리다이렉트할 수 없습니다.");
            return;
        }

        UserPrincipal principal = (UserPrincipal) authentication.getPrincipal();
        log.info("[OAuth2] 로그인 성공: {} ({})", principal.getEmail(), principal.getId());

        // 1. 토큰 생성
        String accessToken = jwtTokenProvider.generateAccessToken(authentication);
        String refreshToken = jwtTokenProvider.generateRefreshToken(authentication);

        // 2. Refresh Token -> HttpOnly Cookie 저장 (보안 강화)
        addRefreshTokenCookie(response, refreshToken);

        // 3. 리다이렉트 (Access Token만 Query Param으로 전달)
        String targetUrl = UriComponentsBuilder.fromUriString(redirectUri)
                .queryParam("accessToken", accessToken)
                .build().toUriString();

        getRedirectStrategy().sendRedirect(request, response, targetUrl);
    }

    private void addRefreshTokenCookie(HttpServletResponse response, String refreshToken) {
        Cookie cookie = new Cookie("refresh_token", refreshToken);
        cookie.setPath("/");
        cookie.setHttpOnly(true); // 자바스크립트 접근 불가 (XSS 방어)
        cookie.setSecure(false);  // https 적용 시 true로 변경 필요 (로컬 개발은 false)
        cookie.setMaxAge(refreshTokenExpirationMs / 1000); // 초 단위 변환
        response.addCookie(cookie);
    }
}