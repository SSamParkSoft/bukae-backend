package com.java.bookae.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 모든 HTTP 요청에 대해 JWT 토큰을 검증하고, 유효한 토큰으로부터 사용자 인증 정보를 추출하여
 * Spring Security의 SecurityContext에 설정하는 역할을 하는 필터입니다.
 * OncePerRequestFilter를 상속받아 요청당 한 번만 실행되도록 보장합니다.
 */
@Slf4j // Lombok을 사용하여 로깅을 위한 'log' 객체를 자동 생성합니다.
@Component // Spring 컨테이너에 의해 관리되는 빈으로 등록합니다.
@RequiredArgsConstructor // final 필드에 대한 생성자를 자동으로 생성합니다.
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtTokenProvider tokenProvider; // JWT 토큰의 생성 및 유효성 검증을 담당하는 Provider 주입

    /**
     * 실제 필터링 로직을 수행하는 메서드입니다.
     * 모든 HTTP 요청이 이 필터를 통과하며, JWT 토큰을 검사하여 인증 처리를 합니다.
     * @param request HTTP 요청 객체
     * @param response HTTP 응답 객체
     * @param filterChain 필터 체인 (다음 필터 또는 서블릿으로 요청을 전달)
     * @throws ServletException 서블릿 관련 예외
     * @throws IOException 입출력 예외
     */
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        try {
            // HTTP 요청 헤더에서 JWT 토큰을 추출합니다.
            String jwt = getJwtFromRequest(request);

            // 토큰이 존재하고 유효성 검증에 성공하면 인증 정보를 설정합니다.
            if (StringUtils.hasText(jwt) && tokenProvider.validateToken(jwt)) {
                // JWT 토큰으로부터 Authentication 객체를 가져옵니다.
                Authentication authentication = tokenProvider.getAuthentication(jwt);
                // SecurityContextHolder에 Authentication 객체를 설정하여 현재 사용자를 인증 상태로 만듭니다.
                // 이로써 해당 요청이 처리되는 동안 Spring Security는 이 사용자가 인증되었음을 인지합니다.
                SecurityContextHolder.getContext().setAuthentication(authentication);
            }
        } catch (Exception ex) {
            // 인증 과정에서 예외 발생 시 로그를 기록합니다.
            log.error("Security Context에 사용자 인증 정보를 설정할 수 없습니다.", ex);
        }

        // 다음 필터 또는 서블릿으로 요청을 전달합니다.
        filterChain.doFilter(request, response);
    }

    /**
     * HTTP 요청 헤더에서 JWT 토큰을 추출하는 유틸리티 메서드입니다.
     * "Authorization: Bearer <token>" 형식에서 <token> 부분을 추출합니다.
     * @param request HTTP 요청 객체
     * @return 추출된 JWT 토큰 문자열, 없으면 null
     */
    private String getJwtFromRequest(HttpServletRequest request) {
        String bearerToken = request.getHeader("Authorization"); // Authorization 헤더를 가져옵니다.
        // "Bearer " 접두사로 시작하는지 확인하고 토큰 부분만 추출합니다.
        if (StringUtils.hasText(bearerToken) && bearerToken.startsWith("Bearer ")) {
            return bearerToken.substring(7); // "Bearer " (7글자) 이후의 문자열이 토큰입니다.
        }
        return null; // 토큰이 없으면 null 반환
    }
}
