package com.java.bukae.security.handler;

import com.java.bukae.security.jwt.JwtTokenProvider;
import com.java.bukae.security.oauth.CustomOAuth2User;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response, Authentication authentication) throws IOException {

        // 1. 인증된 사용자 가져오기 (로그용)
        CustomOAuth2User customUser = (CustomOAuth2User) authentication.getPrincipal();

        // 2. [수정] 토큰 생성
        // Authentication 객체를 그대로 넘기면 Provider가 알아서 ID/Email/Role을 추출합니다.
        // 기존: createAccessToken(...) -> 오류 발생 원인 & Role 누락됨
        // 변경: generateAccessToken(...) -> 오류 해결 & Role 포함됨
        String accessToken = jwtTokenProvider.generateAccessToken(authentication);
        String refreshToken = jwtTokenProvider.generateRefreshToken(authentication);

        log.info("소셜 로그인 성공. 토큰 발급 완료 (User: {})", customUser.getName());

        // 3. 프론트엔드로 리다이렉트
        String targetUrl = UriComponentsBuilder.fromUriString("http://localhost:3000/oauth/callback")
                .queryParam("accessToken", accessToken)
                .queryParam("refreshToken", refreshToken)
                .build().toUriString();

        getRedirectStrategy().sendRedirect(request, response, targetUrl);
    }
}