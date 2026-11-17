package com.java.bukae.security.jwt;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.java.bukae.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.jwt.JwtValidationException;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class JwtAuthenticationEntryPointTest {

    private final ObjectMapper objectMapper = JsonMapper.builder().findAndAddModules().build();
    private final JwtAuthenticationEntryPoint entryPoint = new JwtAuthenticationEntryPoint(objectMapper);

    @Test
    void operationalStateFailureReturns503WithoutRefreshSignal() throws Exception {
        var request = new MockHttpServletRequest("GET", "/api/v1/users/me");
        var response = new MockHttpServletResponse();
        entryPoint.commence(request, response,
                new org.springframework.security.authentication.AuthenticationServiceException("unavailable",
                        new com.java.bukae.security.authstate.AuthStateUnavailableException("unavailable")));
        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(response.getHeader("Retry-After")).isEqualTo("1");
        assertThat(objectMapper.readTree(response.getContentAsString()).path("message").asText())
                .isEqualTo(ErrorCode.AUTH_STATE_UNAVAILABLE.getMessage());
    }

    @Test
    void commence_shouldMapExpiredJwtValidationCauseToTokenExpired() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/users/me");
        MockHttpServletResponse response = new MockHttpServletResponse();
        JwtValidationException cause = new JwtValidationException(
                "jwt validation failed",
                List.of(new OAuth2Error("invalid_token", "Jwt expired at 2026-05-16T00:00:00Z", null))
        );
        InvalidBearerTokenException authException = new InvalidBearerTokenException("Bearer token rejected", cause);

        entryPoint.commence(request, response, authException);

        var errorResponse = objectMapper.readTree(response.getContentAsString());
        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(errorResponse.path("message").asText()).isEqualTo(ErrorCode.TOKEN_EXPIRED.getMessage());
        assertThat(errorResponse.path("path").asText()).isEqualTo("/api/v1/users/me");
    }

    @Test
    void commence_shouldMapMalformedBearerTokenToLoginRequired() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/users/me");
        MockHttpServletResponse response = new MockHttpServletResponse();
        JwtValidationException cause = new JwtValidationException(
                "jwt validation failed",
                List.of(new OAuth2Error("invalid_token", "Malformed token", null))
        );
        InvalidBearerTokenException authException = new InvalidBearerTokenException("Bearer token rejected", cause);

        entryPoint.commence(request, response, authException);

        var errorResponse = objectMapper.readTree(response.getContentAsString());
        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(errorResponse.path("message").asText()).isEqualTo(ErrorCode.LOGIN_REQUIRED.getMessage());
    }

    @Test
    void commence_shouldMapMissingTokenToLoginRequired() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/users/me");
        MockHttpServletResponse response = new MockHttpServletResponse();

        entryPoint.commence(request, response, new InsufficientAuthenticationException("Full authentication is required"));

        var errorResponse = objectMapper.readTree(response.getContentAsString());
        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(errorResponse.path("message").asText()).isEqualTo(ErrorCode.LOGIN_REQUIRED.getMessage());
    }
}
