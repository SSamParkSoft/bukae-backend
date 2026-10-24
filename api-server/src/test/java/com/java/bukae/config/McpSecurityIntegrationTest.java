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

    @RestController
    static class HttpRegressionEndpoints {
        @GetMapping({"/", "/api/v1/mcp-http-regression"})
        String existingHttpContract() { return "unchanged"; }
    }
}
