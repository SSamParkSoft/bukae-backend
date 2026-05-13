package com.java.bukae.security.filter;

import com.java.bukae.common.constants.MdcConstants;
import com.java.bukae.security.principal.UserPrincipal;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.lang.NonNull;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

@Slf4j
public class RequestMdcFilter extends OncePerRequestFilter {

    private static final String HEADER_X_REQUEST_ID = "X-Request-ID";

    @Override
    protected void doFilterInternal(
            @NonNull HttpServletRequest request,
            @NonNull HttpServletResponse response,
            @NonNull FilterChain filterChain) throws ServletException, IOException {

        String traceId = request.getHeader(HEADER_X_REQUEST_ID);
        if (!StringUtils.hasText(traceId)) {
            traceId = UUID.randomUUID().toString().substring(0, 8);
        }
        MDC.put(MdcConstants.TRACE_ID, traceId);

        try {
            filterChain.doFilter(request, response);
        } finally {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication != null && authentication.getPrincipal() instanceof UserPrincipal principal) {
                MDC.put(MdcConstants.USER_EMAIL, principal.getEmail());
                log.debug("[Auth] 인증 컨텍스트 확인 - URI: {}, User: {}", request.getRequestURI(), principal.getEmail());
            }
            MDC.clear();
        }
    }
}
