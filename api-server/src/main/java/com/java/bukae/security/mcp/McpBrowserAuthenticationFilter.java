package com.java.bukae.security.mcp;

import jakarta.servlet.*;
import jakarta.servlet.http.*;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.List;

/** browser 경로에서만 웹 refresh cookie를 재사용한다. /mcp 및 token endpoint에는 적용하지 않는다. */
public final class McpBrowserAuthenticationFilter extends OncePerRequestFilter {
    private final McpBrowserFlowService flows;
    private final HttpSessionCsrfTokenRepository csrf;

    public McpBrowserAuthenticationFilter(
            McpBrowserFlowService flows, HttpSessionCsrfTokenRepository csrf) {
        this.flows = flows;
        this.csrf = csrf;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        // 공개 정적 리소스에 인증을 재구성하면 session 인증 전략이 방금 렌더링한 CSRF를 지운다.
        // 브라우저 인증 경로의 검증은 유지하고, 자산은 웹 로그인 문맥 없이 제공한다.
        if (request.getRequestURI().startsWith("/mcp-auth/assets/")) return true;
        return !(request.getServletPath().equals("/oauth2/authorize")
                || request.getRequestURI().equals("/oauth2/authorize")
                || request.getRequestURI().startsWith("/mcp-auth/"));
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        boolean consentPost =
                request.getMethod().equals("POST")
                        && request.getRequestURI().equals("/oauth2/authorize");
        boolean accepted = false;
        try {
            var user = flows.browserUser(request);
            var context = SecurityContextHolder.createEmptyContext();
            user.ifPresent(
                    value ->
                            context.setAuthentication(
                                    UsernamePasswordAuthenticationToken.authenticated(
                                            value.id().toString(), null, List.of())));
            SecurityContextHolder.setContext(context);
            if (request.getMethod().equals("GET")
                    && request.getRequestURI().equals("/oauth2/authorize")) {
                try {
                    flows.capture(request, user);
                } catch (OAuth2AuthenticationException invalid) {
                    /* SAS returns the protocol error after the same validators. */
                }
            }
            if (consentPost) {
                flows.guardConsent(request, csrf);
                accepted = true;
            }
            chain.doFilter(request, response);
        } catch (ResponseStatusException error) {
            response.sendError(error.getStatusCode().value(), error.getReason());
        } finally {
            if (accepted) flows.finish(request);
            SecurityContextHolder.clearContext();
        }
    }
}
