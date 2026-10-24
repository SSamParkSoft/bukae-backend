package com.java.bukae.security.mcp;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.java.bukae.config.RateLimitConfig;
import io.github.bucket4j.Bucket;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.util.Set;

/** DB·JWT 검증 전에 전용 MCP 진입점의 IP별 요청량을 제한한다. */
public final class McpRequestLimitFilter extends OncePerRequestFilter {
    private static final Set<String> ENDPOINTS = Set.of(
            "/.well-known/oauth-authorization-server", "/.well-known/oauth-protected-resource/mcp",
            "/oauth2/authorize", "/oauth2/token", "/oauth2/revoke", "/oauth2/introspect", "/oauth2/jwks");
    private final RateLimitConfig policy;
    private final Cache<String, Bucket> buckets = Caffeine.newBuilder()
            .maximumSize(1000).expireAfterAccess(Duration.ofHours(1)).build();

    public McpRequestLimitFilter(RateLimitConfig policy) {
        this.policy = policy;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return !(ENDPOINTS.contains(path) || path.equals("/mcp") || path.startsWith("/mcp/")
                || path.equals("/mcp-auth") || path.startsWith("/mcp-auth/"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        // Forwarded 헤더의 신뢰/정규화는 컨테이너 설정에 맡긴다. 원본 헤더는 식별자로 쓰지 않는다.
        var probe = buckets.get(request.getRemoteAddr(), ignored -> policy.resolveBucket())
                .tryConsumeAndReturnRemaining(1);
        if (probe.isConsumed()) {
            chain.doFilter(request, response);
            return;
        }
        response.setStatus(429);
        response.setHeader("Retry-After", Long.toString(Math.max(1,
                (probe.getNanosToWaitForRefill() + 999_999_999L) / 1_000_000_000L)));
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write("{\"code\":\"RATE_LIMITED\",\"message\":\"Too many requests\",\"retryable\":true}");
    }
}
