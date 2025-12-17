package com.java.bukae.security.jwt;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.lang.NonNull;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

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

        // 1. TraceID 생성 (Logback의 %X{traceId} 매핑)
        String traceId = UUID.randomUUID().toString().substring(0, 8);
        MDC.put("traceId", traceId);

        String requestURI = request.getRequestURI();

        // [LOG] 요청 시작
        if (!requestURI.equals("/actuator/health")) {
            log.info("[REQ] URI: {}, Method: {}, IP: {}", requestURI, request.getMethod(), request.getRemoteAddr());
        }

        try {
            // 2. JWT 토큰 추출 및 검증
            String jwt = resolveToken(request);

            if (StringUtils.hasText(jwt) && tokenProvider.validateToken(jwt)) {
                Authentication authentication = tokenProvider.getAuthentication(jwt);
                SecurityContextHolder.getContext().setAuthentication(authentication);

                // [LOG] 인증된 사용자 정보 (Logback의 %X{userEmail} 매핑)
                MDC.put("userEmail", authentication.getName());
            }

            filterChain.doFilter(request, response);

        } catch (Exception ex) {
            log.error("[ERR] Security Filter 예외 발생: {}", ex.getMessage(), ex);
            throw ex;
        } finally {
            // 3. 리소스 정리 (MDC 초기화 필수)
            if (!requestURI.equals("/actuator/health")) {
                log.info("[RES] URI: {}, Status: {}", requestURI, response.getStatus());
            }
            MDC.clear();
        }
    }

    private String resolveToken(HttpServletRequest request) {
        String bearerToken = request.getHeader("Authorization");
        if (StringUtils.hasText(bearerToken) && bearerToken.startsWith("Bearer ")) {
            return bearerToken.substring(7);
        }
        return null;
    }
}