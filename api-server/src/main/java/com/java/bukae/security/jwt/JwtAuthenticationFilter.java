package com.java.bukae.security.jwt;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.lang.NonNull;

import java.io.IOException;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtTokenProvider tokenProvider;

    @Override
    protected void doFilterInternal(
            @NonNull HttpServletRequest request,
            @NonNull HttpServletResponse response,
            @NonNull FilterChain filterChain
    ) throws ServletException, IOException {

        // 1. [TraceID 생성] 요청 전체를 관통하는 고유 ID 생성 (디버깅용)
        String traceId = UUID.randomUUID().toString().substring(0, 8);
        MDC.put("traceId", traceId);

        String requestURI = request.getRequestURI();

        // [LOG] 요청 시작 알림
        log.info("[REQ] 시작 URI: {}, Method: {}", requestURI, request.getMethod());

        try {
            // 2. JWT 토큰 추출
            String jwt = resolveToken(request);

            // 3. 토큰 유효성 검사 및 인증 정보 설정
            if (StringUtils.hasText(jwt) && tokenProvider.validateToken(jwt)) {
                Authentication authentication = tokenProvider.getAuthentication(jwt);
                SecurityContextHolder.getContext().setAuthentication(authentication);

                MDC.put("userEmail", authentication.getName());
                log.debug("[AUTH] 인증 성공: {}", authentication.getName());
            } else {
                log.debug("[AUTH] 익명 사용자 접근 (유효한 토큰 없음)");
            }

            // 4. 다음 필터로 진행
            filterChain.doFilter(request, response);

        } catch (Exception ex) {
            // 예기치 못한 시스템 오류 발생 시 Error 레벨로 기록
            log.error("[ERR] Security Filter 처리 중 오류 발생: {}", ex.getMessage(), ex);
            throw ex; // 예외를 던져서 Spring Security의 예외 처리 루틴이 동작하게 함
        } finally {
            // 5. [Resource Cleanup] 요청 처리가 끝나면 MDC 초기화 (ThreadLocal 메모리 누수 방지)
            log.info("[RES] 종료 URI: {}", requestURI);
            MDC.clear();
        }
    }

    /**
     * Request Header 에서 Bearer 토큰 추출
     */
    private String resolveToken(HttpServletRequest request) {
        String bearerToken = request.getHeader("Authorization");
        if (StringUtils.hasText(bearerToken) && bearerToken.startsWith("Bearer ")) {
            return bearerToken.substring(7);
        }
        return null;
    }
}