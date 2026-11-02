package com.java.bukae.security.mcp;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.config.McpAuthorizationServerConfig;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.server.authorization.*;
import org.springframework.security.oauth2.server.authorization.client.*;
import org.springframework.security.oauth2.server.authorization.settings.*;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;

class McpOAuthRequestPolicyTest {
    private static final String RESOURCE = "https://api.example/mcp";
    private final WebApplicationContextRunner runner =
            new WebApplicationContextRunner()
                    .withConfiguration(
                            AutoConfigurations.of(
                                    SecurityAutoConfiguration.class,
                                    PropertyPlaceholderAutoConfiguration.class,
                                    WebMvcAutoConfiguration.class,
                                    JacksonAutoConfiguration.class))
                    .withUserConfiguration(McpAuthorizationServerConfig.class, Harness.class);

    @Test
    void explicitScopeRequestsNeverDefaultToClientCapabilities() {
        var client = RegisteredClient.from(new Harness().clients().findByClientId("client"))
                .scope("reference:create").build();
        for (var scopes : java.util.List.of(java.util.Set.<String>of(), java.util.Set.of("reference:create"),
                java.util.Set.of("reference:read", "unknown"))) {
            assertThatThrownBy(() -> validateScopes(client, scopes)).isInstanceOf(OAuth2AuthenticationException.class);
        }
        validateScopes(client, java.util.Set.of("reference:read"));
        validateScopes(client, java.util.Set.of("reference:read", "reference:create"));
        assertThatThrownBy(() -> validateScopes(new Harness().clients().findByClientId("client"),
                java.util.Set.of("reference:read", "reference:create"))).isInstanceOf(OAuth2AuthenticationException.class);
    }

    private void validateScopes(RegisteredClient client, java.util.Set<String> scopes) {
        var request = new org.springframework.security.oauth2.server.authorization.authentication
                .OAuth2AuthorizationCodeRequestAuthenticationToken("https://api.example/oauth2/authorize", "client",
                org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated("user", "", java.util.List.of()),
                "https://client.example/callback", "state", scopes,
                java.util.Map.of("resource", RESOURCE, "code_challenge_method", "S256", "code_challenge", "a".repeat(43)));
        new McpOAuthRequestPolicy(RESOURCE).accept(org.springframework.security.oauth2.server.authorization.authentication
                .OAuth2AuthorizationCodeRequestAuthenticationContext.with(request).registeredClient(client).build());
    }

    @Test
    void authOffDoesNotAdvertiseOrExposeEndpointsDespiteWebAuthentication() {
        runner.run(
                context -> {
                    var mvc =
                            MockMvcBuilders.webAppContextSetup(context)
                                    .apply(springSecurity())
                                    .build();
                    mvc.perform(get("/.well-known/oauth-authorization-server"))
                            .andExpect(status().isNotFound());
                    mvc.perform(get("/oauth2/authorize").with(user("web")))
                            .andExpect(status().isForbidden());
                });
    }

    @Test
    void authOnWithoutTransportOrKeysFailsStartup() {
        runner.withPropertyValues("app.mcp.auth.enabled=true")
                .run(context -> assertThat(context).hasFailed());
        runner.withPropertyValues(
                        "app.mcp.auth.enabled=true",
                        "app.mcp.enabled=true",
                        "app.mcp.auth.issuer=https://api.example",
                        "app.mcp.auth.resource=" + RESOURCE)
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void sasEnforcesS256ResourceAndConfidentialCodeRefreshAndAudience() throws Exception {
        String key = new RSAKeyGenerator(2048).keyID("test-kid").generate().toJSONString();
        var fixtureRunner =
                new WebApplicationContextRunner()
                        .withConfiguration(
                                AutoConfigurations.of(
                                        SecurityAutoConfiguration.class,
                                        PropertyPlaceholderAutoConfiguration.class,
                                        WebMvcAutoConfiguration.class,
                                        JacksonAutoConfiguration.class))
                        .withUserConfiguration(FeasibilityAuthorizationServer.class, Harness.class);
        fixtureRunner
                .withPropertyValues(
                        "app.mcp.enabled=true",
                        "app.mcp.auth.enabled=true",
                        "app.mcp.auth.issuer=https://api.example",
                        "app.mcp.auth.resource=" + RESOURCE,
                        "app.mcp.auth.signing-key-jwk=" + key,
                        "app.mcp.auth.encryption-key="
                                + Base64.getEncoder().encodeToString(new byte[32]))
                .run(
                        context -> {
                            assertThat(context).hasNotFailed();
                            var mvc =
                                    MockMvcBuilders.webAppContextSetup(context)
                                            .apply(springSecurity())
                                            .build();
                            String verifier = "a".repeat(43);
                            String challenge =
                                    Base64.getUrlEncoder()
                                            .withoutPadding()
                                            .encodeToString(
                                                    MessageDigest.getInstance("SHA-256")
                                                            .digest(
                                                                    verifier.getBytes(
                                                                            StandardCharsets
                                                                                    .US_ASCII)));
                            String code = authorize(mvc, challenge, "S256", RESOURCE);
                            assertThat(code).isNotBlank();
                            for (var invalid :
                                    new String[][] {
                                        {challenge, "plain", RESOURCE},
                                        {challenge, "S256", "https://other.example/mcp"}
                                    }) {
                                String invalidCode =
                                        authorize(mvc, invalid[0], invalid[1], invalid[2]);
                                assertThat(invalidCode).isNull();
                            }
                            mvc.perform(
                                            post("/oauth2/token")
                                                    .with(httpBasic("client", "fixture-secret"))
                                                    .param("grant_type", "authorization_code")
                                                    .param("code", code)
                                                    .param(
                                                            "redirect_uri",
                                                            "https://client.example/callback")
                                                    .param("code_verifier", verifier)
                                                    .param("resource", "https://other.example/mcp"))
                                    .andExpect(status().isBadRequest())
                                    .andExpect(jsonPath("$.error").value("invalid_target"));
                            mvc.perform(
                                            post("/oauth2/token")
                                                    .with(httpBasic("client", "fixture-secret"))
                                                    .param("grant_type", "authorization_code")
                                                    .param("code", code)
                                                    .param(
                                                            "redirect_uri",
                                                            "https://client.example/callback")
                                                    .param("code_verifier", verifier))
                                    .andExpect(status().isBadRequest())
                                    .andExpect(jsonPath("$.error").value("invalid_target"));
                            mvc.perform(
                                            post("/oauth2/token")
                                                    .with(httpBasic("client", "fixture-secret"))
                                                    .param("grant_type", "authorization_code")
                                                    .param("code", code)
                                                    .param(
                                                            "redirect_uri",
                                                            "https://client.example/callback")
                                                    .param("code_verifier", verifier)
                                                    .param("resource", RESOURCE, RESOURCE))
                                    .andExpect(status().isBadRequest());
                            var tokenResponse =
                                    mvc.perform(
                                                    post("/oauth2/token")
                                                            .with(
                                                                    httpBasic(
                                                                            "client",
                                                                            "fixture-secret"))
                                                            .param(
                                                                    "grant_type",
                                                                    "authorization_code")
                                                            .param("code", code)
                                                            .param(
                                                                    "redirect_uri",
                                                                    "https://client.example/callback")
                                                            .param("code_verifier", verifier)
                                                            .param("resource", RESOURCE))
                                            .andExpect(status().isOk())
                                            .andReturn();
                            var json =
                                    new ObjectMapper()
                                            .readTree(
                                                    tokenResponse
                                                            .getResponse()
                                                            .getContentAsString());
                            String refresh = json.path("refresh_token").asText();
                            assertThat(refresh).isNotBlank();
                            var claims =
                                    com.nimbusds.jwt.SignedJWT.parse(
                                                    json.path("access_token").asText())
                                            .getJWTClaimsSet();
                            assertThat(claims.getAudience()).containsExactly(RESOURCE);
                            assertThat(claims.getStringClaim("client_id")).isEqualTo("client");
                            assertThat(claims.getStringClaim("authorization_id")).isNotBlank();
                            mvc.perform(
                                            post("/oauth2/token")
                                                    .with(httpBasic("client", "fixture-secret"))
                                                    .param("grant_type", "refresh_token")
                                                    .param("refresh_token", refresh)
                                                    .param("resource", "https://other.example/mcp"))
                                    .andExpect(status().isBadRequest())
                                    .andExpect(jsonPath("$.error").value("invalid_target"));
                            mvc.perform(
                                            post("/oauth2/token")
                                                    .with(httpBasic("client", "fixture-secret"))
                                                    .param("grant_type", "refresh_token")
                                                    .param("refresh_token", refresh))
                                    .andExpect(status().isBadRequest())
                                    .andExpect(jsonPath("$.error").value("invalid_target"));
                            mvc.perform(
                                            post("/oauth2/token")
                                                    .with(httpBasic("client", "fixture-secret"))
                                                    .param("grant_type", "refresh_token")
                                                    .param("refresh_token", refresh)
                                                    .param("resource", RESOURCE, RESOURCE))
                                    .andExpect(status().isBadRequest())
                                    .andExpect(jsonPath("$.error").value("invalid_target"));
                            mvc.perform(
                                            post("/oauth2/token")
                                                    .with(httpBasic("client", "fixture-secret"))
                                                    .param("grant_type", "refresh_token")
                                                    .param("refresh_token", refresh)
                                                    .param("resource", RESOURCE))
                                    .andExpect(status().isOk())
                                    .andExpect(jsonPath("$.refresh_token").isNotEmpty());
                            mvc.perform(
                                            post("/oauth2/token")
                                                    .with(httpBasic("client", "fixture-secret"))
                                                    .param("grant_type", "client_credentials"))
                                    .andExpect(status().isBadRequest())
                                    .andExpect(jsonPath("$.error").value("unsupported_grant_type"));
                            mvc.perform(get("/.well-known/oauth-authorization-server"))
                                    .andExpect(status().isOk())
                                    .andExpect(
                                            jsonPath("$.code_challenge_methods_supported[0]")
                                                    .value("S256"));
                        });
    }

    private static String authorize(MockMvc mvc, String challenge, String method, String resource)
            throws Exception {
        var response =
                mvc.perform(
                                get("/oauth2/authorize")
                                        .with(user("11111111-1111-4111-8111-111111111111"))
                                        .queryParam("response_type", "code")
                                        .queryParam("client_id", "client")
                                        .queryParam(
                                                "redirect_uri", "https://client.example/callback")
                                        .queryParam("scope", "reference:read")
                                        .queryParam("state", "client-state")
                                        .queryParam("code_challenge", challenge)
                                        .queryParam("code_challenge_method", method)
                                        .queryParam("resource", resource))
                        .andReturn()
                        .getResponse();
        if (response.getRedirectedUrl() == null) {
            assertThat(response.getStatus()).isEqualTo(400);
            return null;
        }
        return UriComponentsBuilder.fromUri(URI.create(response.getRedirectedUrl()))
                .build()
                .getQueryParams()
                .getFirst("code");
    }

    @Configuration(proxyBeanMethods = false)
    static class FeasibilityAuthorizationServer {
        @Bean
        AuthorizationServerSettings settings() {
            return AuthorizationServerSettings.builder().issuer("https://api.example").build();
        }

        @Bean
        com.nimbusds.jose.jwk.source.JWKSource<com.nimbusds.jose.proc.SecurityContext> jwks(
                @org.springframework.beans.factory.annotation.Value(
                                "${app.mcp.auth.signing-key-jwk}")
                        String value)
                throws Exception {
            return new com.nimbusds.jose.jwk.source.ImmutableJWKSet<>(
                    new com.nimbusds.jose.jwk.JWKSet(com.nimbusds.jose.jwk.RSAKey.parse(value)));
        }

        @Bean
        org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer<
                        org.springframework.security.oauth2.server.authorization.token
                                .JwtEncodingContext>
                claims() {
            return context ->
                    context.getClaims()
                            .audience(new java.util.ArrayList<>(java.util.List.of(RESOURCE)))
                            .claim("client_id", context.getRegisteredClient().getClientId())
                            .claim("authorization_id", context.getAuthorization().getId());
        }

        @Bean
        @org.springframework.core.annotation.Order(-10)
        SecurityFilterChain fixtureChain(
                HttpSecurity http, OAuth2AuthorizationService authorizations) throws Exception {
            var as =
                    org.springframework.security.oauth2.server.authorization.config.annotation.web
                            .configurers.OAuth2AuthorizationServerConfigurer.authorizationServer();
            var policy = new McpOAuthRequestPolicy(RESOURCE);
            return http.securityMatcher(as.getEndpointsMatcher())
                    .with(
                            as,
                            config ->
                                    config.authorizationEndpoint(
                                                    endpoint ->
                                                            endpoint.authenticationProviders(
                                                                    providers ->
                                                                            providers.forEach(
                                                                                    provider -> {
                                                                                        if (provider
                                                                                                instanceof
                                                                                                org
                                                                                                                        .springframework
                                                                                                                        .security
                                                                                                                        .oauth2
                                                                                                                        .server
                                                                                                                        .authorization
                                                                                                                        .authentication
                                                                                                                        .OAuth2AuthorizationCodeRequestAuthenticationProvider
                                                                                                                code)
                                                                                            code
                                                                                                    .setAuthenticationValidator(
                                                                                                            policy);
                                                                                    })))
                                            .tokenEndpoint(
                                                    endpoint ->
                                                            endpoint.accessTokenRequestConverters(
                                                                            converters ->
                                                                                    converters
                                                                                            .removeIf(
                                                                                                    converter ->
                                                                                                            !(converter
                                                                                                                            instanceof
                                                                                                                            org
                                                                                                                                    .springframework
                                                                                                                                    .security
                                                                                                                                    .oauth2
                                                                                                                                    .server
                                                                                                                                    .authorization
                                                                                                                                    .web
                                                                                                                                    .authentication
                                                                                                                                    .OAuth2AuthorizationCodeAuthenticationConverter
                                                                                                                    || converter
                                                                                                                            instanceof
                                                                                                                            org
                                                                                                                                    .springframework
                                                                                                                                    .security
                                                                                                                                    .oauth2
                                                                                                                                    .server
                                                                                                                                    .authorization
                                                                                                                                    .web
                                                                                                                                    .authentication
                                                                                                                                    .OAuth2RefreshTokenAuthenticationConverter)))
                                                                    .authenticationProviders(
                                                                            providers ->
                                                                                    providers
                                                                                            .replaceAll(
                                                                                                    provider ->
                                                                                                            policy
                                                                                                                    .bindResource(
                                                                                                                            provider,
                                                                                                                            authorizations)))))
                    .authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
                    .build();
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableWebSecurity
    static class Harness {
        @Bean
        RegisteredClientRepository clients() {
            return new InMemoryRegisteredClientRepository(
                    RegisteredClient.withId("registered")
                            .clientId("client")
                            .clientSecret("{noop}fixture-secret")
                            .clientAuthenticationMethod(
                                    ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                            .authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN)
                            .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
                            .redirectUri("https://client.example/callback")
                            .scope("reference:read")
                            .clientSettings(ClientSettings.builder().requireProofKey(true).build())
                            .tokenSettings(
                                    TokenSettings.builder().reuseRefreshTokens(false).build())
                            .build());
        }

        @Bean
        OAuth2AuthorizationService authorizations() {
            return new InMemoryOAuth2AuthorizationService();
        }

        @Bean
        SecurityFilterChain fallback(HttpSecurity http) throws Exception {
            return http.authorizeHttpRequests(a -> a.anyRequest().permitAll()).build();
        }
    }
}
