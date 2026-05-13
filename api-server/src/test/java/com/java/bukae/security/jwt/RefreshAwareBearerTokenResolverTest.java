package com.java.bukae.security.jwt;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

class RefreshAwareBearerTokenResolverTest {

    private final RefreshAwareBearerTokenResolver resolver = new RefreshAwareBearerTokenResolver();

    @Test
    void resolve_shouldIgnoreAuthorizationHeaderOnRefreshEndpoint() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/auth/refresh");
        request.addHeader("Authorization", "Bearer expired-access-token");

        assertThat(resolver.resolve(request)).isNull();
    }

    @Test
    void resolve_shouldResolveAuthorizationHeaderOnProtectedEndpoint() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/users/me");
        request.addHeader("Authorization", "Bearer access-token");

        assertThat(resolver.resolve(request)).isEqualTo("access-token");
    }

    @Test
    void resolve_shouldRejectQueryParameterTokens() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/users/me");
        request.setParameter("access_token", "leaked-query-token");

        assertThat(resolver.resolve(request)).isNull();
    }
}
