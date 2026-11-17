package com.java.bukae.config;

import com.java.bukae.security.handler.OAuth2AuthenticationFailureHandler;
import com.java.bukae.security.handler.OAuth2AuthenticationSuccessHandler;
import com.java.bukae.security.jwt.JwtAccessDeniedHandler;
import com.java.bukae.security.jwt.JwtAuthenticationEntryPoint;
import com.java.bukae.security.jwt.UserAccessTokenValidator;
import com.java.bukae.security.oauth.CustomOAuth2UserService;
import com.java.bukae.security.repository.HttpCookieOAuth2AuthorizationRequestRepository;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidationException;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class SecurityConfigTest {

    @Test
    void jwtDecoder_appendsUserAccessValidatorAfterStandardValidators() {
        UserAccessTokenValidator userValidator = mock(UserAccessTokenValidator.class);
        given(userValidator.validate(any())).willReturn(OAuth2TokenValidatorResult.failure(
                new OAuth2Error("invalid_token", "user access state rejected", null)));
        SecurityConfig config = configWith(userValidator);
        configureJwt(config);

        JwtDecoder decoder = config.jwtDecoder();

        assertThatThrownBy(() -> decoder.decode(token(configuredKey(), UUID.randomUUID())))
                .isInstanceOf(JwtValidationException.class)
                .hasMessageContaining("user access state rejected");
        verify(userValidator).validate(any());
    }

    @Test
    void jwtDecoder_doesNotSilentlyBypassMissingRequiredValidator() {
        SecurityConfig config = configWith(null);
        configureJwt(config);
        JwtDecoder decoder = config.jwtDecoder();

        assertThatThrownBy(() -> decoder.decode(token(configuredKey(), UUID.randomUUID())))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void jwtDecoder_invalidStandardClaimsNeverLookupAccount() {
        UserAccessTokenValidator userValidator = mock(UserAccessTokenValidator.class);
        SecurityConfig config = configWith(userValidator);
        configureJwt(config);
        ReflectionTestUtils.setField(config, "jwtAudience", "other-audience");
        assertThatThrownBy(() -> config.jwtDecoder().decode(token(configuredKey(), UUID.randomUUID())))
                .isInstanceOf(JwtValidationException.class);
        org.mockito.Mockito.verifyNoInteractions(userValidator);
    }

    private SecurityConfig configWith(UserAccessTokenValidator userValidator) {
        return new SecurityConfig(
                mock(JwtAuthenticationEntryPoint.class),
                mock(JwtAccessDeniedHandler.class),
                mock(CustomOAuth2UserService.class),
                mock(OAuth2AuthenticationSuccessHandler.class),
                mock(OAuth2AuthenticationFailureHandler.class),
                mock(HttpCookieOAuth2AuthorizationRequestRepository.class),
                mock(ObjectProvider.class, Answers.RETURNS_DEFAULTS),
                userValidator);
    }

    private void configureJwt(SecurityConfig config) {
        ReflectionTestUtils.setField(config, "jwtSecret", "jwt-test-secret-012345678901234567890");
        ReflectionTestUtils.setField(config, "jwtIssuer", "https://issuer.example.test");
        ReflectionTestUtils.setField(config, "jwtAudience", "bukae-api");
        ReflectionTestUtils.setField(config, "jwtClockSkewSeconds", 60L);
    }

    private String token(SecretKey key, UUID userId) {
        Instant now = Instant.now();
        return Jwts.builder()
                .issuer("https://issuer.example.test")
                .subject(userId.toString())
                .audience().add("bukae-api").and()
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(60)))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
    }

    private SecretKey configuredKey() {
        return Keys.hmacShaKeyFor("jwt-test-secret-012345678901234567890".getBytes(StandardCharsets.UTF_8));
    }
}
