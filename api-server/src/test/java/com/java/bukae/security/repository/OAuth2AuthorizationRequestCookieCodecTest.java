package com.java.bukae.security.repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;

import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OAuth2AuthorizationRequestCookieCodecTest {

    private final OAuth2AuthorizationRequestCookieCodec codec =
            new OAuth2AuthorizationRequestCookieCodec(new ObjectMapper(), "cookie-signing-secret");

    @Test
    void encodeAndDecode_shouldRoundTripAuthorizationRequest() {
        OAuth2AuthorizationRequest request = OAuth2AuthorizationRequest.authorizationCode()
                .authorizationUri("https://accounts.google.com/o/oauth2/v2/auth")
                .clientId("client-id")
                .redirectUri("https://api.bukae.app/login/oauth2/code/google")
                .scopes(Set.of("email", "profile"))
                .state("state-value")
                .additionalParameters(Map.of("nonce", "nonce-value"))
                .attributes(Map.of("registration_id", "google"))
                .build();

        String encoded = codec.encode(request);
        OAuth2AuthorizationRequest decoded = codec.decode(encoded);

        assertThat(encoded).contains(".");
        assertThat(decoded.getAuthorizationUri()).isEqualTo(request.getAuthorizationUri());
        assertThat(decoded.getClientId()).isEqualTo(request.getClientId());
        assertThat(decoded.getRedirectUri()).isEqualTo(request.getRedirectUri());
        assertThat(decoded.getScopes()).containsExactlyInAnyOrder("email", "profile");
        assertThat(decoded.getState()).isEqualTo("state-value");
        assertThat(decoded.getAdditionalParameters()).containsEntry("nonce", "nonce-value");
        assertThat(decoded.getAttributes()).containsEntry("registration_id", "google");
    }

    @Test
    void decode_shouldRejectTamperedCookieValue() {
        OAuth2AuthorizationRequest request = OAuth2AuthorizationRequest.authorizationCode()
                .authorizationUri("https://accounts.google.com/o/oauth2/v2/auth")
                .clientId("client-id")
                .redirectUri("https://api.bukae.app/login/oauth2/code/google")
                .scopes(Set.of("email"))
                .state("state-value")
                .build();

        String encoded = codec.encode(request);

        assertThatThrownBy(() -> codec.decode(encoded + "tampered"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("signature is invalid");
    }
}
