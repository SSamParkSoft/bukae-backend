package com.java.bukae.security.mcp;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.server.authorization.client.*;
import org.springframework.security.oauth2.server.authorization.settings.*;
import org.springframework.util.Assert;

import java.net.URI;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.*;

/** 운영자가 설치마다 실행하는 도구. 스키마는 적용하지 않으며 secret은 최초 출력에서만 제공한다. */
public final class McpClientProvisioner {
    private McpClientProvisioner() {}

    public record Provisioned(RegisteredClient client, String secret) {}

    public static Provisioned create(String name, String redirect, String method) {
        validateRedirect(redirect);
        Assert.hasText(name, "Client display name is required");
        Assert.isTrue(name.length() <= 200, "Client display name is too long");
        Assert.isTrue(
                Set.of("client_secret_basic", "client_secret_post").contains(method),
                "Unsupported client authentication method");
        byte[] entropy = new byte[32];
        new SecureRandom().nextBytes(entropy);
        String secret = Base64.getUrlEncoder().withoutPadding().encodeToString(entropy);
        var client =
                RegisteredClient.withId(UUID.randomUUID().toString())
                        .clientId(UUID.randomUUID().toString())
                        .clientName(name)
                        .clientSecret("{bcrypt}" + new BCryptPasswordEncoder().encode(secret))
                        .clientAuthenticationMethod(new ClientAuthenticationMethod(method))
                        .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                        .authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN)
                        .redirectUri(redirect)
                        .scope("reference:read")
                        .clientSettings(
                                ClientSettings.builder()
                                        .requireProofKey(true)
                                        .requireAuthorizationConsent(true)
                                        .build())
                        .tokenSettings(
                                TokenSettings.builder()
                                        .authorizationCodeTimeToLive(Duration.ofMinutes(5))
                                        .accessTokenTimeToLive(Duration.ofMinutes(10))
                                        .refreshTokenTimeToLive(Duration.ofDays(7))
                                        .reuseRefreshTokens(false)
                                        .build())
                        .build();
        return new Provisioned(client, secret);
    }

    public static void validate(RegisteredClient client) {
        Assert.isTrue(
                client.getRedirectUris().size() == 1,
                "MCP installation requires one exact callback");
        client.getRedirectUris().forEach(McpClientProvisioner::validateRedirect);
        Assert.isTrue(
                client.getTokenSettings()
                        .getAccessTokenFormat()
                        .equals(OAuth2TokenFormat.SELF_CONTAINED),
                "MCP access tokens must be signed JWTs");

        Assert.isTrue(
                !client.getTokenSettings().isX509CertificateBoundAccessTokens(),
                "MCP access tokens do not support certificate binding");
        Assert.isTrue(
                client.getClientSecret() != null && client.getClientSecret().startsWith("{bcrypt}"),
                "MCP client secret must be bcrypt encoded");
        Assert.isTrue(
                client.getClientAuthenticationMethods().size() == 1
                        && client.getClientAuthenticationMethods().stream()
                                .allMatch(
                                        m ->
                                                Set.of("client_secret_basic", "client_secret_post")
                                                        .contains(m.getValue())),
                "MCP client must use one confidential authentication method");
        Assert.isTrue(
                client.getAuthorizationGrantTypes()
                        .equals(
                                Set.of(
                                        AuthorizationGrantType.AUTHORIZATION_CODE,
                                        AuthorizationGrantType.REFRESH_TOKEN)),
                "MCP client supports code and refresh grants only");
        Assert.isTrue(
                client.getScopes().equals(Set.of("reference:read"))
                        && client.getClientSettings().isRequireProofKey()
                        && client.getClientSettings().isRequireAuthorizationConsent(),
                "MCP client requires PKCE and explicit consent");
        Assert.isTrue(
                !client.getTokenSettings().isReuseRefreshTokens()
                        && client.getTokenSettings()
                                .getAuthorizationCodeTimeToLive()
                                .equals(Duration.ofMinutes(5))
                        && client.getTokenSettings()
                                .getAccessTokenTimeToLive()
                                .equals(Duration.ofMinutes(10))
                        && client.getTokenSettings()
                                .getRefreshTokenTimeToLive()
                                .equals(Duration.ofDays(7)),
                "MCP token lifetimes/rotation do not match policy");
    }

    private static void validateRedirect(String redirect) {
        var uri = URI.create(redirect);
        Assert.isTrue(
                "https".equals(uri.getScheme())
                        && uri.getHost() != null
                        && uri.getUserInfo() == null
                        && uri.getFragment() == null,
                "Client callback must be an exact HTTPS URI without user info or fragment");
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 1 && args[0].equals("keys")) {
            var jwk =
                    new com.nimbusds.jose.jwk.gen.RSAKeyGenerator(3072)
                            .keyID(UUID.randomUUID().toString())
                            .generate();
            byte[] encryption = new byte[32];
            new SecureRandom().nextBytes(encryption);
            System.out.println("MCP_AUTH_SIGNING_KEY_JWK=" + jwk.toJSONString());
            System.out.println(
                    "MCP_AUTH_ENCRYPTION_KEY=" + Base64.getEncoder().encodeToString(encryption));
            return;
        }
        if (args.length != 1 || !args[0].equals("client"))
            throw new IllegalArgumentException("Use keys or client");
        var issued =
                create(
                        required("MCP_PROVISION_CLIENT_NAME"),
                        required("MCP_PROVISION_REDIRECT_URI"),
                        required("MCP_PROVISION_AUTH_METHOD"));
        var dataSource =
                new DriverManagerDataSource(
                        required("MCP_PROVISION_JDBC_URL"),
                        required("MCP_PROVISION_DB_USER"),
                        required("MCP_PROVISION_DB_PASSWORD"));
        new JdbcRegisteredClientRepository(new JdbcTemplate(dataSource)).save(issued.client());
        System.out.println("client_id=" + issued.client().getClientId());
        System.out.println("client_secret=" + issued.secret());
    }

    private static String required(String name) {
        String value = System.getenv(name);
        Assert.hasText(value, "Missing environment variable: " + name);
        return value;
    }
}
