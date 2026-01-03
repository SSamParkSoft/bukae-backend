package com.java.bukae.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.exception.ErrorResponse;
import io.github.bucket4j.Bucket;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

/**
 * <h2>Rate Limit 필터</h2>
 * <p>
 * 클라이언트 IP를 기준으로 요청 횟수를 제한하여 DDoS 공격 및 시스템 과부하를 방지합니다.
 * Bucket4j를 사용하여 효율적인 토큰 버킷 알고리즘을 구현했습니다.
 * </p>
 * <p>
 * <b>Memory Optimization:</b><br>
 * Caffeine Cache를 도입하여 최대 1,000개의 IP만 유지하고 1시간 후 만료시킵니다.
 * 이는 t3.small (2GB RAM) 등 저사양 환경에서의 OOM(Out of Memory)을 방지합니다.
 * </p>
 */
@Slf4j
@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private final RateLimitConfig rateLimitConfig;
    private final ObjectMapper objectMapper;
    private final Cache<String, Bucket> bucketCache;

    public RateLimitFilter(RateLimitConfig rateLimitConfig, ObjectMapper objectMapper) {
        this.rateLimitConfig = rateLimitConfig;
        this.objectMapper = objectMapper;
        // Caffeine Cache 설정: t3.small 메모리 보호
        this.bucketCache = Caffeine.newBuilder()
                .maximumSize(1000) // 최대 1,000개 IP 저장
                .expireAfterWrite(1, TimeUnit.HOURS) // 1시간 동안 활동 없으면 제거
                .build();
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
            @NonNull FilterChain filterChain)
            throws ServletException, IOException {

        String clientIp = getClientIp(request);
        Bucket bucket = bucketCache.get(clientIp, key -> rateLimitConfig.resolveBucket());

        if (bucket.tryConsume(1)) {
            filterChain.doFilter(request, response);
        } else {
            log.warn("⛔ [Rate Limit] 요청 제한 초과 - IP: {}", clientIp);
            sendErrorResponse(response);
        }
    }

    /**
     * 클라이언트의 실제 IP 주소를 추출합니다.
     * 프록시(Nginx 등)를 거친 경우 X-Forwarded-For 헤더를 우선 확인합니다.
     */
    private String getClientIp(HttpServletRequest request) {
        String ip = request.getHeader("X-Forwarded-For");
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getHeader("Proxy-Client-IP");
        }
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getHeader("WL-Proxy-Client-IP");
        }
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getRemoteAddr();
        }
        return ip;
    }

    private void sendErrorResponse(HttpServletResponse response) throws IOException {
        response.setStatus(429); // Too Many Requests
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");

        ErrorResponse errorResponse = ErrorResponse.of(ErrorCode.TOO_MANY_REQUESTS);
        response.getWriter().write(objectMapper.writeValueAsString(errorResponse));
    }
}
