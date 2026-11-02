package com.java.bukae.security.mcp;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.settings.*;
import org.springframework.util.Assert;

import java.net.URI;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.*;

/** 수동 발급과 DCR의 공통 저장 계약. 동적 등록은 사용자 권한이나 연결을 만들지 않는다. */
public final class McpClientPolicy {
    public static final String DYNAMIC_SETTING = "bukae.mcp.dcr";
    private static final Set<String> METHODS = Set.of("none", "client_secret_basic", "client_secret_post");
    private McpClientPolicy() {}

    public record IssuedClient(RegisteredClient client, String secret) {}

    public static IssuedClient create(String name, Set<String> redirects, String method,
            Set<AuthorizationGrantType> grants, boolean dynamic) {
        return create(name, redirects, method, grants, dynamic, Set.of(McpScopePolicy.READ));
    }

    public static IssuedClient create(String name, Set<String> redirects, String method,
            Set<AuthorizationGrantType> grants, boolean dynamic, Set<String> scopes) {
        Assert.isTrue(McpScopePolicy.validGrant(scopes), "Unsupported MCP scope set");
        Assert.hasText(name, "Client display name is required");
        Assert.isTrue(name.length() <= 200, "Client display name is too long");
        Assert.isTrue(METHODS.contains(method), "Unsupported client authentication method");
        String secret = null;
        if (!"none".equals(method)) {
            byte[] entropy = new byte[32];
            new SecureRandom().nextBytes(entropy);
            secret = Base64.getUrlEncoder().withoutPadding().encodeToString(entropy);
        }
        var settings = ClientSettings.builder().requireProofKey(true).requireAuthorizationConsent(true);
        if (dynamic) settings.setting(DYNAMIC_SETTING, true);
        var builder = RegisteredClient.withId(UUID.randomUUID().toString())
                .clientId(UUID.randomUUID().toString()).clientIdIssuedAt(java.time.Instant.now()).clientName(name)
                .clientAuthenticationMethod(new ClientAuthenticationMethod(method))
                .authorizationGrantTypes(values -> values.addAll(grants))
                .redirectUris(values -> values.addAll(redirects)).scopes(values -> values.addAll(scopes))
                .clientSettings(settings.build())
                .tokenSettings(TokenSettings.builder()
                        .authorizationCodeTimeToLive(Duration.ofMinutes(5))
                        .accessTokenTimeToLive(Duration.ofMinutes(10))
                        .refreshTokenTimeToLive(Duration.ofDays(7)).reuseRefreshTokens(false).build());
        if (secret != null) builder.clientSecret("{bcrypt}" + new BCryptPasswordEncoder().encode(secret));
        var client = builder.build();
        validate(client);
        return new IssuedClient(client, secret);
    }

    public static void validate(RegisteredClient client) {
        boolean dynamic = Boolean.TRUE.equals(client.getClientSettings().getSetting(DYNAMIC_SETTING));
        if (dynamic) McpDcrRedirectPolicy.validate(client.getRedirectUris());
        else {
            Assert.isTrue(client.getRedirectUris().size() == 1, "MCP installation requires one exact callback");
            client.getRedirectUris().forEach(McpClientPolicy::validateLegacyRedirect);
        }
        var methods = client.getClientAuthenticationMethods();
        Assert.isTrue(methods.size() == 1 && methods.stream().allMatch(m -> METHODS.contains(m.getValue())),
                "MCP client must use one supported authentication method");
        boolean publicClient = methods.contains(ClientAuthenticationMethod.NONE);
        Assert.isTrue(publicClient ? dynamic && client.getClientSecret() == null
                        : client.getClientSecret() != null && client.getClientSecret().startsWith("{bcrypt}"),
                "MCP public clients require DCR and no secret; confidential secrets must be bcrypt encoded");
        var grants = client.getAuthorizationGrantTypes();
        Assert.isTrue(grants.contains(AuthorizationGrantType.AUTHORIZATION_CODE)
                        && Set.of(AuthorizationGrantType.AUTHORIZATION_CODE, AuthorizationGrantType.REFRESH_TOKEN).containsAll(grants)
                        && (dynamic || grants.contains(AuthorizationGrantType.REFRESH_TOKEN)),
                "MCP client supports code and optional refresh grants only");
        Assert.isTrue(McpScopePolicy.validGrant(client.getScopes())
                        && client.getClientSettings().isRequireProofKey()
                        && client.getClientSettings().isRequireAuthorizationConsent(),
                "MCP client requires PKCE and explicit consent");
        var tokens = client.getTokenSettings();
        Assert.isTrue(tokens.getAccessTokenFormat().equals(OAuth2TokenFormat.SELF_CONTAINED)
                        && !tokens.isX509CertificateBoundAccessTokens(),
                "MCP access tokens require unbound signed JWTs");
        Assert.isTrue(!tokens.isReuseRefreshTokens()
                        && tokens.getAuthorizationCodeTimeToLive().equals(Duration.ofMinutes(5))
                        && tokens.getAccessTokenTimeToLive().equals(Duration.ofMinutes(10))
                        && tokens.getRefreshTokenTimeToLive().equals(Duration.ofDays(7)),
                "MCP token lifetimes/rotation do not match policy");
    }

    private static void validateLegacyRedirect(String redirect) {
        var uri = URI.create(redirect);
        Assert.isTrue("https".equals(uri.getScheme()) && uri.getHost() != null
                        && uri.getUserInfo() == null && uri.getFragment() == null,
                "Client callback must be an exact HTTPS URI without user info or fragment");
    }
}
