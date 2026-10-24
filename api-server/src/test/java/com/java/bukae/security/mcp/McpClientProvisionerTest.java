package com.java.bukae.security.mcp;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;

class McpClientProvisionerTest {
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
