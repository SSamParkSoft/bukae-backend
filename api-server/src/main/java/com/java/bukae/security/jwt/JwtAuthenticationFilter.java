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

import com.java.bukae.common.constants.MdcConstants;

/**
 * JWT 인증을 처리하는 필터.
 * <p>
 * <b>주요 역할:</b>
 * <ol>
 * <li>HTTP 요청 헤더에서 JWT 토큰 추출</li>
 * <li>토큰 유효성 검증 (JwtTokenProvider 위임)</li>
 * <li>검증 성공 시 SecurityContext에 Authentication 객체 저장 (로그인 처리)</li>
 * <li>로깅을 위한 TraceID 생성 및 MDC 설정</li>
 * </ol>
 * </p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtTokenProvider tokenProvider;
    private static final String HEADER_X_REQUEST_ID = "X-Request-ID"; // LB나 FE 에서 넘겨주는 추적 ID 헤더

    @Override
    protected void doFilterInternal(
            @NonNull HttpServletRequest request,
            @NonNull HttpServletResponse response,
            @NonNull FilterChain filterChain) throws ServletException, IOException {

        // 1. TraceID 설정 (분산 추적용)
        // 외부(NGINX/FE)에서 넘어온 ID가 있으면 사용하고, 없으면 새로 생성
        String traceId = request.getHeader(HEADER_X_REQUEST_ID);
        if (!StringUtils.hasText(traceId)) {
            traceId = UUID.randomUUID().toString().substring(0, 8);
        }
        MDC.put(MdcConstants.TRACE_ID, traceId);

        String requestURI = request.getRequestURI();

        try {
            // 2. JWT 토큰 추출
            String token = resolveToken(request);

            // 3. 토큰 유효성 검증
            // [Fix] Refresh Token 요청(/api/v1/auth/refresh)일 경우, Access Token 만료 여부와 상관없이
            // 통과시켜야 함
            // (클라이언트가 만료된 Access Token을 헤더에 달고 요청하는 경우가 많음)
            if (StringUtils.hasText(token) && !requestURI.equals("/api/v1/auth/refresh")) {
                // validateToken이 실패하면 예외(JwtException 계열)를 던짐
                tokenProvider.validateToken(token);

                // 검증 성공 시 인증 객체 생성 및 저장
                Authentication authentication = tokenProvider.getAuthentication(token);
                SecurityContextHolder.getContext().setAuthentication(authentication);

                // 로그 추적을 위해 사용자 정보 MDC 에 추가
                MDC.put(MdcConstants.USER_EMAIL, authentication.getName());
                log.debug("[Auth] 인증 성공 - URI: {}, User: {}", requestURI, authentication.getName());
            }

        } catch (Exception ex) {
            // [중요] 필터 내 예외는 SecurityContext를 설정하지 않고,
            // request 속성에 예외 정보를 저장하여 AuthenticationEntryPoint에서 처리하도록 함.
            request.setAttribute("exception", ex);

            // 상세 로그는 이미 Provider에서 남겼으므로 여기서는 흐름만 기록
            log.debug("[Auth] 인증 실패 ({}) - URI: {}", ex.getClass().getSimpleName(), requestURI);

            SecurityContextHolder.clearContext();
        }

        // 4. 다음 필터로 진행
        // (인증에 실패했더라도, 인증이 필요 없는 공개 API일 수 있으므로 일단 통과시킴)
        try {
            filterChain.doFilter(request, response);
        } finally {
            // 5. 리소스 정리 (ThreadLocal인 MDC 반드시 초기화)
            MDC.clear();
        }
    }

    private String resolveToken(HttpServletRequest request) {
        // 1. Authorization 헤더 검사
        String bearerToken = request.getHeader("Authorization");
        if (StringUtils.hasText(bearerToken) && bearerToken.startsWith("Bearer ")) {
            return bearerToken.substring(7);
        }

        // 2. SSE 연동 등 헤더를 사용할 수 없는 경우를 대비해 쿼리 스트링 검사
        String queryToken = request.getParameter("token");
        if (StringUtils.hasText(queryToken)) {
            return queryToken;
        }

        return null;
    }
}
