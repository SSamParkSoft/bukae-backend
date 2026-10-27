package com.java.bukae.config;

import com.java.bukae.security.mcp.McpAuthorizationService;
import com.java.bukae.security.mcp.McpBrowserFlowService;
import com.java.bukae.security.mcp.McpClientProvisioner;
import com.java.bukae.security.handler.OAuth2AuthenticationFailureHandler;
import com.java.bukae.security.handler.OAuth2AuthenticationSuccessHandler;
import com.java.bukae.security.jwt.JwtAccessDeniedHandler;
import com.java.bukae.security.jwt.JwtAuthenticationEntryPoint;
import com.java.bukae.security.jwt.UserAccessTokenValidator;
import com.java.bukae.security.oauth.CustomOAuth2UserService;
import com.java.bukae.security.repository.HttpCookieOAuth2AuthorizationRequestRepository;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import io.modelcontextprotocol.server.McpStatelessSyncServer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.autoconfigure.security.oauth2.client.servlet.OAuth2ClientAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.DispatcherServletAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.ServletWebServerFactoryAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.server.authorization.client.InMemoryRegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.mockito.Mockito.verify;

/** 실제 AS/MCP/web 필터 체인과 SDK Servlet의 우선순위를 검증하며 업무 service/DB는 띄우지 않는다. */
@SpringBootTest(classes = McpSecurityIntegrationTest.Application.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"app.mcp.enabled=true", "app.jwt.issuer=https://issuer.example.test",
                "app.jwt.audience=bukae-api", "app.jwt.secret=" + McpSecurityIntegrationTest.SECRET})
class McpSecurityIntegrationTest {
    static final String SECRET = "MDEyMzQ1Njc4OTAxMjM0NTY3ODkwMTIzNDU2Nzg5MDE=";
    @LocalServerPort int port;
    @Autowired McpStatelessSyncServer server;
    @MockitoBean UserAccessTokenValidator userAccessTokenValidator;
    @MockitoBean CustomOAuth2UserService customOAuth2UserService;
    @MockitoBean OAuth2AuthenticationSuccessHandler successHandler;
    @MockitoBean OAuth2AuthenticationFailureHandler failureHandler;
    @MockitoBean HttpCookieOAuth2AuthorizationRequestRepository authorizationRequestRepository;
    @MockitoBean ClientRegistrationRepository clientRegistrationRepository;

    @Test
    void publicBearerClientIdentificationRejectsUnknownAndDuplicateParameters() {
        var issued = com.java.bukae.security.mcp.McpClientPolicy.create("Claude",
                java.util.Set.of("https://claude.ai/api/mcp/auth_callback"), "none",
                java.util.Set.of(org.springframework.security.oauth2.core.AuthorizationGrantType.AUTHORIZATION_CODE,
                        org.springframework.security.oauth2.core.AuthorizationGrantType.REFRESH_TOKEN), true);
        var handler = new com.java.bukae.security.mcp.McpPublicClientAuthentication(
                new InMemoryRegisteredClientRepository(issued.client()));
        var request = new org.springframework.mock.web.MockHttpServletRequest("POST", "/oauth2/token");
        request.setParameter("grant_type", "refresh_token");
        request.setParameter("refresh_token", "bearer");
        request.setParameter("client_id", "unknown");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> handler.authenticate(handler.convert(request)))
                .isInstanceOf(org.springframework.security.oauth2.core.OAuth2AuthenticationException.class);
        request.setParameter("client_id", issued.client().getClientId(), issued.client().getClientId());
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> handler.convert(request))
                .isInstanceOf(org.springframework.security.oauth2.core.OAuth2AuthenticationException.class);
        request.setParameter("client_id", issued.client().getClientId());
        request.setParameter("grant_type", "refresh_token", "authorization_code");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> handler.convert(request))
                .isInstanceOf(org.springframework.security.oauth2.core.OAuth2AuthenticationException.class);
    }

    @Test
    void emptyRegistryRequiresDcr() {
        var jdbc = mock(org.springframework.jdbc.core.JdbcTemplate.class);
        given(jdbc.queryForList("select id from oauth2_registered_client", String.class))
                .willReturn(List.of());
        var config = new McpAuthorizationPersistenceConfig();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> config.mcpRegisteredClients(jdbc, false))
                .isInstanceOf(IllegalStateException.class);
        assertThat(config.mcpRegisteredClients(jdbc, true)).isNotNull();
    }

    @Test
    void enabledNativeServletStaysBlockedWhileRealWebChainKeepsItsAuthenticationContract() throws Exception {
        given(userAccessTokenValidator.validate(any())).willReturn(OAuth2TokenValidatorResult.success());
        var key = Keys.hmacShaKeyFor(Base64.getDecoder().decode(SECRET));
        var now = Instant.now();
        var token = Jwts.builder().subject(UUID.randomUUID().toString())
                .issuer("https://issuer.example.test").audience().add("bukae-api").and()
                .issuedAt(Date.from(now)).expiration(Date.from(now.plusSeconds(60)))
                .signWith(key, Jwts.SIG.HS256).compact();
        var client = HttpClient.newHttpClient();
        assertThat(server.listTools()).isEmpty();
        assertThat(send(client, "/.well-known/oauth-protected-resource/mcp", "GET", null, false)).isEqualTo(404);
        assertThat(send(client, "/", "GET", null, false)).isEqualTo(200);
        assertThat(send(client, "/api/v1/mcp-http-regression", "GET", null, false)).isEqualTo(401);
        assertThat(send(client, "/api/v1/mcp-http-regression", "GET", token, false)).isEqualTo(200);
        verify(userAccessTokenValidator, atLeastOnce()).validate(any());
        for (String method : List.of("GET", "POST", "DELETE")) {
            assertThat(send(client, "/mcp", method, null, false)).isEqualTo(403);
            assertThat(send(client, "/mcp", method, token, false)).isEqualTo(403);
            assertThat(send(client, "/mcp", method, null, true)).isEqualTo(403);
            assertThat(send(client, "/mcp", method, token, true)).isEqualTo(403);
        }
    }

    @Test
    void provisionedClientSecretsAuthenticateWithProductionWebPasswordEncoder() throws Exception {
        String signingKey = new com.nimbusds.jose.jwk.gen.RSAKeyGenerator(2048)
                .keyID("client-auth-test").generate().toJSONString();
        var installed = List.of(
                McpClientProvisioner.create("Basic", "https://client.example/callback", "client_secret_basic"),
                McpClientProvisioner.create("Post", "https://client.example/callback", "client_secret_post"));
        var clients = new InMemoryRegisteredClientRepository(
                installed.stream().map(McpClientProvisioner.Provisioned::client).toList());
        new WebApplicationContextRunner()
                .withUserConfiguration(ClientAuthenticationApplication.class)
                .withPropertyValues("app.mcp.enabled=true", "app.mcp.auth.enabled=true",
                        "app.mcp.auth.issuer=https://api.example", "app.mcp.auth.resource=https://api.example/mcp",
                        "app.mcp.auth.signing-key-jwk=" + signingKey,
                        "app.mcp.auth.encryption-key=" + Base64.getEncoder().encodeToString(new byte[32]),
                        "app.cors.allowed-origins=http://localhost:3000",
                        "app.jwt.issuer=https://issuer.example.test", "app.jwt.audience=bukae-api",
                        "app.jwt.secret=" + SECRET)
                .withBean(UserAccessTokenValidator.class, () -> userAccessTokenValidator)
                .withBean(CustomOAuth2UserService.class, () -> customOAuth2UserService)
                .withBean(OAuth2AuthenticationSuccessHandler.class, () -> successHandler)
                .withBean(OAuth2AuthenticationFailureHandler.class, () -> failureHandler)
                .withBean(HttpCookieOAuth2AuthorizationRequestRepository.class, () -> authorizationRequestRepository)
                .withBean(ClientRegistrationRepository.class, () -> clientRegistrationRepository)
                .withBean(RegisteredClientRepository.class, () -> clients)
                .withBean(McpAuthorizationService.class, () -> mock(McpAuthorizationService.class))
                .withBean(McpBrowserFlowService.class, () -> mock(McpBrowserFlowService.class))
                .withBean(HttpSessionCsrfTokenRepository.class, HttpSessionCsrfTokenRepository::new)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    // 실제 web bean의 raw BCrypt 계약과 MCP의 {bcrypt} 계약을 함께 검증한다.
                    var webEncoder = context.getBean(PasswordEncoder.class);
                    assertThat(webEncoder).isInstanceOf(BCryptPasswordEncoder.class);
                    assertThat(webEncoder.matches("web-password", webEncoder.encode("web-password"))).isTrue();
                    var mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
                    for (var installation : installed) {
                        boolean basic = installation.client().getClientAuthenticationMethods()
                                .contains(ClientAuthenticationMethod.CLIENT_SECRET_BASIC);
                        for (boolean validSecret : List.of(true, false)) {
                            var request = post("/oauth2/token")
                                    .param("grant_type", "authorization_code").param("code", "nonexistent-code")
                                    .param("redirect_uri", "https://client.example/callback")
                                    .param("code_verifier", "a".repeat(43)).param("resource", "https://api.example/mcp");
                            String secret = validSecret ? installation.secret() : "incorrect-secret";
                            if (basic) request.with(httpBasic(installation.client().getClientId(), secret));
                            else request.param("client_id", installation.client().getClientId()).param("client_secret", secret);
                            mvc.perform(request).andExpect(status().is(validSecret ? 400 : 401))
                                    .andExpect(jsonPath("$.error").value(validSecret ? "invalid_grant" : "invalid_client"));
                        }
                        var wrongMethod = post("/oauth2/token")
                                .param("grant_type", "authorization_code").param("code", "nonexistent-code");
                        if (basic) wrongMethod.param("client_id", installation.client().getClientId())
                                .param("client_secret", installation.secret());
                        else wrongMethod.with(httpBasic(installation.client().getClientId(), installation.secret()));
                        mvc.perform(wrongMethod).andExpect(status().isUnauthorized())
                                .andExpect(jsonPath("$.error").value("invalid_client"));
                    }
                });
    }

    private int send(HttpClient client, String path, String method, String token, boolean cookie) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .method(method, HttpRequest.BodyPublishers.noBody());
        if (token != null) request.header("Authorization", "Bearer " + token);
        if (cookie) request.header("Cookie", "refresh_token=test-web-session");
        return client.send(request.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    @Configuration(proxyBeanMethods = false)
    @Import({McpConfig.class, McpAuthorizationServerConfig.class, SecurityConfig.class, JwtAuthenticationEntryPoint.class,
            JwtAccessDeniedHandler.class, HttpRegressionEndpoints.class})
    @ImportAutoConfiguration({ServletWebServerFactoryAutoConfiguration.class,
            DispatcherServletAutoConfiguration.class, WebMvcAutoConfiguration.class, JacksonAutoConfiguration.class,
            PropertyPlaceholderAutoConfiguration.class, SecurityAutoConfiguration.class,
            SecurityFilterAutoConfiguration.class, OAuth2ClientAutoConfiguration.class})
    static class Application { }

    @Configuration(proxyBeanMethods = false)
    @Import({McpAuthorizationServerConfig.class, SecurityConfig.class, JwtAuthenticationEntryPoint.class,
            JwtAccessDeniedHandler.class})
    @ImportAutoConfiguration({WebMvcAutoConfiguration.class, JacksonAutoConfiguration.class,
            PropertyPlaceholderAutoConfiguration.class, SecurityAutoConfiguration.class,
            OAuth2ClientAutoConfiguration.class})
    static class ClientAuthenticationApplication { }

    @RestController
    static class HttpRegressionEndpoints {
        @GetMapping({"/", "/api/v1/mcp-http-regression"})
        String existingHttpContract() { return "unchanged"; }
    }
}
