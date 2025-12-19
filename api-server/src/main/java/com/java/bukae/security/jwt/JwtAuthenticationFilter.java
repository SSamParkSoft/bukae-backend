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
    private static final String TRACE_ID_KEY = "traceId";
    private static final String HEADER_X_REQUEST_ID = "X-Request-ID"; // LB나 FE 에서 넘겨주는 추적 ID 헤더

    @Override
    protected void doFilterInternal(
            @NonNull HttpServletRequest request,
            @NonNull HttpServletResponse response,
            @NonNull FilterChain filterChain
    ) throws ServletException, IOException {

        // 1. TraceID 설정 (분산 추적용)
        // 외부(NGINX/FE)에서 넘어온 ID가 있으면 사용하고, 없으면 새로 생성
        String traceId = request.getHeader(HEADER_X_REQUEST_ID);
        if (!StringUtils.hasText(traceId)) {
            traceId = UUID.randomUUID().toString().substring(0, 8);
        }
        MDC.put(TRACE_ID_KEY, traceId);

        String requestURI = request.getRequestURI();

        try {
            // 2. JWT 토큰 추출
            String token = resolveToken(request);

            // 3. 토큰 유효성 검증
            // validateToken 내부에서 만료/위변조 시 false 반환 및 로그 출력됨
            if (StringUtils.hasText(token) && tokenProvider.validateToken(token)) {
                Authentication authentication = tokenProvider.getAuthentication(token);
                SecurityContextHolder.getContext().setAuthentication(authentication);

                // 로그 추적을 위해 사용자 정보 MDC 에 추가
                MDC.put("userEmail", authentication.getName());
                log.debug("[Auth] 인증 성공 - URI: {}, User: {}", requestURI, authentication.getName());
            }

        } catch (Exception ex) {
            // [중요] 필터 내 예외는 SecurityContext를 설정하지 않고 로그만 남긴 후 다음 체인으로 넘깁니다.
            // 여기서 예외를 던지면(throw) AuthenticationEntryPoint가 동작하지 않고 500 에러가 발생할 수 있습니다.
            log.error("[Auth] 인증 필터 처리 중 오류 발생 - URI: {}", requestURI, ex);

            // 필요 시 SecurityContext를 명시적으로 비움 (일반적으로는 이미 비어있음)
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

    /**
     * Request Header 에서 Authorization Bearer 토큰 추출
     */
    private String resolveToken(HttpServletRequest request) {
        String bearerToken = request.getHeader("Authorization");
        if (StringUtils.hasText(bearerToken) && bearerToken.startsWith("Bearer ")) {
            return bearerToken.substring(7);
        }
        return null;
    }
}