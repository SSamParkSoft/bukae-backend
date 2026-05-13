package com.java.bukae.security.repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.Set;

@Component
public class OAuth2AuthorizationRequestCookieCodec {

    private static final String HMAC_ALGORITHM = "HmacSHA256";

    private final ObjectMapper objectMapper;
    private final byte[] signingSecret;

    public OAuth2AuthorizationRequestCookieCodec(
            ObjectMapper objectMapper,
            @Value("${app.security.cookie-signing-secret}") String signingSecret) {
        this.objectMapper = objectMapper;
        this.signingSecret = signingSecret.getBytes(StandardCharsets.UTF_8);
    }

    public String encode(OAuth2AuthorizationRequest request) {
        try {
            StoredAuthorizationRequest stored = StoredAuthorizationRequest.from(request);
            String payload = Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(objectMapper.writeValueAsBytes(stored));
            return payload + "." + sign(payload);
        } catch (Exception e) {
            throw new IllegalArgumentException("OAuth2 authorization request cookie encoding failed", e);
        }
    }

    public OAuth2AuthorizationRequest decode(String encoded) {
        if (encoded == null || encoded.isBlank()) {
            return null;
        }
        String[] parts = encoded.split("\\.", 2);
        if (parts.length != 2 || !sign(parts[0]).equals(parts[1])) {
            throw new IllegalArgumentException("OAuth2 authorization request cookie signature is invalid");
        }
        try {
            byte[] payload = Base64.getUrlDecoder().decode(parts[0]);
            StoredAuthorizationRequest stored = objectMapper.readValue(payload, StoredAuthorizationRequest.class);
            return stored.toAuthorizationRequest();
        } catch (Exception e) {
            throw new IllegalArgumentException("OAuth2 authorization request cookie decoding failed", e);
        }
    }

    private String sign(String payload) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(signingSecret, HMAC_ALGORITHM));
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("OAuth2 authorization request cookie signing failed", e);
        }
    }

    record StoredAuthorizationRequest(
            String authorizationUri,
            String clientId,
            String redirectUri,
            Set<String> scopes,
            String state,
            Map<String, Object> additionalParameters,
            Map<String, Object> attributes) {

        static StoredAuthorizationRequest from(OAuth2AuthorizationRequest request) {
            return new StoredAuthorizationRequest(
                    request.getAuthorizationUri(),
                    request.getClientId(),
                    request.getRedirectUri(),
                    request.getScopes(),
                    request.getState(),
                    request.getAdditionalParameters(),
                    request.getAttributes());
        }

        OAuth2AuthorizationRequest toAuthorizationRequest() {
            return OAuth2AuthorizationRequest.authorizationCode()
                    .authorizationUri(authorizationUri)
                    .clientId(clientId)
                    .redirectUri(redirectUri)
                    .scopes(scopes)
                    .state(state)
                    .additionalParameters(additionalParameters)
                    .attributes(attributes)
                    .build();
        }
    }
}
