package com.java.bukae.security.mcp;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;

class McpClientProvisionerTest {
    @Test
    void dynamicPublicAndCodeOnlyClientsKeepExactStoredContract() {
        var issued = McpClientPolicy.create("Claude", java.util.Set.of("https://claude.ai/api/mcp/auth_callback"),
                "none", java.util.Set.of(org.springframework.security.oauth2.core.AuthorizationGrantType.AUTHORIZATION_CODE), true);
        assertThat(issued.secret()).isNull();
        assertThat(issued.client().getClientSecret()).isNull();
        assertThat(issued.client().getClientIdIssuedAt()).isNotNull();
        assertThat(issued.client().getAuthorizationGrantTypes()).hasSize(1);
        McpClientPolicy.validate(issued.client());
        assertThatThrownBy(() -> McpClientPolicy.validate(RegisteredClient.from(issued.client())
                .clientSecret("{bcrypt}unexpected").build())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> McpClientPolicy.validate(RegisteredClient.from(issued.client())
                .redirectUris(uris -> { uris.clear(); uris.add("https://evil.example/callback"); }).build()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void publicAndConfidentialAllowedScopesMayUpgradeWithoutChangingGrants() {
        for (String method : java.util.List.of("none", "client_secret_basic", "client_secret_post")) {
            var issued = McpClientPolicy.create("Claude", java.util.Set.of(McpDcrRedirectPolicy.CLAUDE),
                    method, java.util.Set.of(org.springframework.security.oauth2.core.AuthorizationGrantType.AUTHORIZATION_CODE), true);
            var upgraded = RegisteredClient.from(issued.client()).scope("reference:create").build();
            McpClientPolicy.validate(upgraded);
            assertThat(upgraded.getAuthorizationGrantTypes()).isEqualTo(issued.client().getAuthorizationGrantTypes());
            assertThatThrownBy(() -> McpClientPolicy.validate(RegisteredClient.from(upgraded)
                    .scopes(values -> values.remove("reference:read")).build()))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void oldThirtyDayClientIsRejectedUntilReprovisioned() {
        var provisioned = McpClientProvisioner.create("App", "https://client.example/callback", "client_secret_basic");
        var legacy = RegisteredClient.from(provisioned.client())
                .tokenSettings(org.springframework.security.oauth2.server.authorization.settings.TokenSettings
                        .withSettings(provisioned.client().getTokenSettings().getSettings())
                        .refreshTokenTimeToLive(java.time.Duration.ofDays(30)).build()).build();
        assertThatThrownBy(() -> McpClientProvisioner.validate(legacy)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void eachInstallationGetsUniqueHashedSecretAndClosedSettings() {
        var first =
                McpClientProvisioner.create(
                        "Fixture App", "https://client.example/callback", "client_secret_basic");
        var second =
                McpClientProvisioner.create(
                        "Fixture App", "https://client.example/callback", "client_secret_post");
        assertThat(first.client().getTokenSettings().getRefreshTokenTimeToLive())
                .isEqualTo(java.time.Duration.ofDays(7));
        McpClientProvisioner.validate(first.client());
        McpClientProvisioner.validate(second.client());
        assertThat(first.client().getClientId()).isNotEqualTo(second.client().getClientId());
        assertThat(first.client().getClientSecret()).doesNotContain(first.secret());
        assertThat(
                        PasswordEncoderFactories.createDelegatingPasswordEncoder()
                                .matches(first.secret(), first.client().getClientSecret()))
                .isTrue();
        assertThatThrownBy(
                        () ->
                                McpClientProvisioner.create(
                                        "App",
                                        "https://client.example/cb#fragment",
                                        "client_secret_basic"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(
                        () ->
                                McpClientProvisioner.create(
                                        "App", "https://client.example/cb", "none"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(
                        () ->
                                McpClientProvisioner.validate(
                                        RegisteredClient.from(first.client())
                                                .clientSecret("{noop}secret")
                                                .build()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(
                        () ->
                                McpClientProvisioner.validate(
                                        RegisteredClient.from(first.client())
                                                .tokenSettings(
                                                        org.springframework.security.oauth2.server
                                                                .authorization.settings
                                                                .TokenSettings.withSettings(
                                                                        first.client()
                                                                                .getTokenSettings()
                                                                                .getSettings())
                                                                .x509CertificateBoundAccessTokens(
                                                                        true)
                                                                .build())
                                                .build()))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
