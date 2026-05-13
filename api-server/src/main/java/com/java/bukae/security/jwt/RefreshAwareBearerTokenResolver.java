package com.java.bukae.security.jwt;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;

/**
 * Resolves bearer tokens for protected APIs while keeping refresh cookie flow independent.
 */
public class RefreshAwareBearerTokenResolver implements BearerTokenResolver {

    private static final String REFRESH_ENDPOINT = "/api/v1/auth/refresh";

    private final DefaultBearerTokenResolver delegate = new DefaultBearerTokenResolver();

    public RefreshAwareBearerTokenResolver() {
        this.delegate.setAllowUriQueryParameter(false);
        this.delegate.setAllowFormEncodedBodyParameter(false);
    }

    @Override
    public String resolve(HttpServletRequest request) {
        // Refresh uses an HttpOnly cookie, not the access token.
        // Ignore Authorization here so an expired access token cannot block token rotation.
        if (REFRESH_ENDPOINT.equals(request.getRequestURI())) {
            return null;
        }
        return delegate.resolve(request);
    }
}
