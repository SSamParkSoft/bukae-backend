package com.java.bukae.security.filter;

import com.java.bukae.security.admin.AdminCookieAccessService;
import com.java.bukae.security.util.CookieUtils;
import com.java.bukae.user.entity.account.Role;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

@Slf4j
@RequiredArgsConstructor
public class AdminSwaggerAccessFilter extends OncePerRequestFilter {

    private static final String REFRESH_TOKEN_COOKIE_NAME = "refresh_token";

    private final AdminCookieAccessService adminCookieAccessService;

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        if (!isAdminSwaggerPath(resolveRequestPath(request))) {
            filterChain.doFilter(request, response);
            return;
        }

        applyNoStoreHeaders(response);

        if (hasAdminAuthority(SecurityContextHolder.getContext().getAuthentication())) {
            filterChain.doFilter(request, response);
            return;
        }

        if (hasBearerToken(request)) {
            filterChain.doFilter(request, response);
            return;
        }

        String refreshToken = CookieUtils.getCookie(request, REFRESH_TOKEN_COOKIE_NAME)
                .map(Cookie::getValue)
                .orElse("");
        if (!StringUtils.hasText(refreshToken)) {
            filterChain.doFilter(request, response);
            return;
        }

        AdminCookieAccessService.AdminCookieAccess access =
                adminCookieAccessService.verifyRefreshSession(refreshToken);
        if (!access.authenticated()) {
            response.sendError(HttpServletResponse.SC_UNAUTHORIZED);
            return;
        }
        if (!access.admin()) {
            response.sendError(HttpServletResponse.SC_FORBIDDEN);
            return;
        }

        UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                "admin-refresh-session:" + access.userId(),
                null,
                List.of(new SimpleGrantedAuthority(Role.ADMIN.getKey()))
        );
        authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
        SecurityContextHolder.getContext().setAuthentication(authentication);

        logAccessAllowed(request.getRequestURI(), access);
        filterChain.doFilter(request, response);
    }

    private boolean hasAdminAuthority(Authentication authentication) {
        return authentication != null
                && authentication.isAuthenticated()
                && authentication.getAuthorities().stream()
                .anyMatch(authority -> Role.ADMIN.getKey().equals(authority.getAuthority()));
    }

    private void applyNoStoreHeaders(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store, no-cache, max-age=0, must-revalidate");
        response.setHeader("Pragma", "no-cache");
        response.setDateHeader("Expires", 0);
    }

    private boolean hasBearerToken(HttpServletRequest request) {
        String authorization = request.getHeader("Authorization");
        return StringUtils.hasText(authorization) && authorization.regionMatches(true, 0, "Bearer ", 0, 7);
    }

    private void logAccessAllowed(String path, AdminCookieAccessService.AdminCookieAccess access) {
        if ("/admin/swagger".equals(path) || "/v3/api-docs".equals(path) || path.startsWith("/v3/api-docs/")) {
            log.info("관리자 Swagger 접근 허용: path={} userId={}", path, access.userId());
            return;
        }
        log.debug("관리자 Swagger 리소스 접근 허용: path={} userId={}", path, access.userId());
    }

    private boolean isAdminSwaggerPath(String path) {
        return "/admin/swagger".equals(path)
                || path.startsWith("/admin/swagger/")
                || "/swagger-ui.html".equals(path)
                || path.startsWith("/swagger-ui/")
                || "/v3/api-docs".equals(path)
                || path.startsWith("/v3/api-docs/")
                || path.startsWith("/webjars/swagger-ui/");
    }

    private String resolveRequestPath(HttpServletRequest request) {
        String servletPath = request.getServletPath();
        if (StringUtils.hasText(servletPath)) {
            return servletPath;
        }
        String requestUri = request.getRequestURI();
        String contextPath = request.getContextPath();
        if (StringUtils.hasText(contextPath) && requestUri.startsWith(contextPath)) {
            return requestUri.substring(contextPath.length());
        }
        return requestUri;
    }
}
