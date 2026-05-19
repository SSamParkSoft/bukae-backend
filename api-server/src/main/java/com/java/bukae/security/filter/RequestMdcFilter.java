package com.java.bukae.security.filter;

import com.java.bukae.common.constants.MdcConstants;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.lang.NonNull;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class RequestMdcFilter extends OncePerRequestFilter {

    private static final String HEADER_X_REQUEST_ID = "X-Request-ID";
    private static final Pattern PROJECT_PATH_PATTERN = Pattern.compile(
            "^/api/v\\d+/projects/([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})(?:/.*)?$"
    );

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
        MDC.put("httpMethod", request.getMethod());
        MDC.put("requestPath", request.getRequestURI());
        extractProjectId(request.getRequestURI())
                .ifPresent(projectId -> MDC.put(MdcConstants.PROJECT_ID, projectId));

        try {
            filterChain.doFilter(request, response);
        } finally {
            MDC.clear();
        }
    }

    private java.util.Optional<String> extractProjectId(String requestUri) {
        if (!StringUtils.hasText(requestUri)) {
            return java.util.Optional.empty();
        }
        Matcher matcher = PROJECT_PATH_PATTERN.matcher(requestUri);
        if (!matcher.matches()) {
            return java.util.Optional.empty();
        }
        return java.util.Optional.of(matcher.group(1));
    }
}
