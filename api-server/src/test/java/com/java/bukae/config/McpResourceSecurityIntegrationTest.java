package com.java.bukae.config;

import com.java.bukae.security.handler.OAuth2AuthenticationFailureHandler;
import com.java.bukae.security.handler.OAuth2AuthenticationSuccessHandler;
import com.java.bukae.security.jwt.JwtAccessDeniedHandler;
import com.java.bukae.security.jwt.JwtAuthenticationEntryPoint;
import com.java.bukae.security.jwt.UserAccessTokenValidator;
import com.java.bukae.security.oauth.CustomOAuth2UserService;
import com.java.bukae.security.repository.HttpCookieOAuth2AuthorizationRequestRepository;
import com.java.bukae.user.controller.McpConnectionController;
import com.java.bukae.user.service.auth.McpConnectionService;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import io.modelcontextprotocol.server.McpStatelessSyncServer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.security.oauth2.client.servlet.OAuth2ClientAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.DispatcherServletAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.ServletWebServerFactoryAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

/** 실제 Tomcat/production resource·web 체인. DB 상태만 대체하며 JWT decoder/filter는 그대로 실행한다. */
@SpringBootTest(classes = McpResourceSecurityIntegrationTest.Application.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"app.mcp.enabled=true", "app.mcp.auth.enabled=true",
                "app.mcp.auth.issuer=https://api.example.test", "app.mcp.auth.resource=https://api.example.test/mcp",
                "app.cors.allowed-origins=http://localhost:3000", "app.jwt.issuer=https://web.example.test",
                "app.jwt.audience=bukae-api", "app.jwt.secret=" + McpSecurityIntegrationTest.SECRET})
class McpResourceSecurityIntegrationTest {
    private static final String ISSUER = "https://api.example.test";
    private static final String RESOURCE = ISSUER + "/mcp";
    private static final String FAMILY = "immutable-authorization-family";
    private static final UUID USER = UUID.randomUUID();
    private static final UUID CONNECTION = UUID.randomUUID();
    private static final RSAKey KEY = key("current");
    private static final RSAKey PREVIOUS_KEY = key("previous");
    private final HttpClient http = HttpClient.newHttpClient();
    @LocalServerPort int port;
    @Autowired McpStatelessSyncServer server;
    @MockitoBean McpConnectionService connections;
    @MockitoBean RegisteredClientRepository clients;
    @MockitoBean UserAccessTokenValidator userAccessTokenValidator;
    @MockitoBean CustomOAuth2UserService customOAuth2UserService;
    @MockitoBean OAuth2AuthenticationSuccessHandler successHandler;
    @MockitoBean OAuth2AuthenticationFailureHandler failureHandler;
    @MockitoBean HttpCookieOAuth2AuthorizationRequestRepository authorizationRequestRepository;
    @MockitoBean ClientRegistrationRepository clientRegistrationRepository;

    @BeforeEach
    void activeConnection() {
        given(userAccessTokenValidator.validate(any())).willReturn(OAuth2TokenValidatorResult.success());
        given(connections.findActiveFamily(FAMILY)).willReturn(active());
        given(connections.listActive(USER)).willReturn(List.of());
        given(clients.findById("registered-id")).willReturn(RegisteredClient.withId("registered-id")
                .clientId("installed-client").authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("https://client.example.test/callback").scope("reference:read").build());
    }

    @Test
    void challengeMetadataAndRealStatelessProtocolKeepProductionToolsEmpty() throws Exception {
        var anonymous = request("/mcp", null, null);
        assertThat(anonymous.statusCode()).isEqualTo(401);
        assertThat(anonymous.headers().firstValue("WWW-Authenticate")).contains(
                "Bearer resource_metadata=\"" + ISSUER + McpResourceSecurityConfig.METADATA_PATH + "\"");
        var metadata = request(McpResourceSecurityConfig.METADATA_PATH, null, null);
        assertThat(metadata.statusCode()).isEqualTo(200);
        assertThat(metadata.body()).contains(RESOURCE, "reference:read", "authorization_servers");
        String token = token(KEY, Map.of());
        assertThat(request("/mcp", token, null).statusCode()).isEqualTo(200);
        assertThat(request("/mcp", token(KEY, Map.of("scope", "reference:read")), null).statusCode()).isEqualTo(200);
        assertThat(request("/mcp", token, "arbitrary-untrusted-session").statusCode()).isEqualTo(200);
        assertThat(request("/mcp", token(PREVIOUS_KEY, Map.of()), null).statusCode()).isEqualTo(200);
        assertThat(server.listTools()).isEmpty();
        var tools = post(token, "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\",\"params\":{}}", null);
        assertThat(tools.statusCode()).isEqualTo(200);
        assertThat(tools.body()).contains("\"tools\":[]");
    }

    @Test
    void everyRequestRechecksFamilyAccountAndDatastoreWithoutPositiveCache() throws Exception {
        String token = token(KEY, Map.of());
        assertThat(request("/mcp", token, null).statusCode()).isEqualTo(200);
        // findActiveFamily returns null for revoked, inactive account and superseded reconnect family alike.
        given(connections.findActiveFamily(FAMILY)).willReturn(null);
        assertThat(request("/mcp", token, null).statusCode()).isEqualTo(401);
        given(connections.findActiveFamily(FAMILY)).willReturn(active());
        assertThat(request("/mcp", token, null).statusCode()).isEqualTo(200);
        given(connections.findActiveFamily(FAMILY)).willThrow(new DataAccessResourceFailureException("offline"));
        assertThat(request("/mcp", token, null).statusCode()).isEqualTo(401);
    }

    @Test
    void signedClaimsMustMatchCurrentOwnershipClientScopeIssuerAudienceAndExpiry() throws Exception {
        for (Map<String, Object> claims : List.<Map<String, Object>>of(
                Map.of("aud", "https://other.example.test/mcp"), Map.of("iss", "https://other.example.test"),
                Map.of("sub", UUID.randomUUID().toString()), Map.of("sub", "not-a-uuid"),
                Map.of("connection_id", UUID.randomUUID().toString()), Map.of("client_id", "other-client"),
                Map.of("authorization_id", "prior-family"), Map.of("scope", "analysis:run"),
                Map.of("scope", "reference:read analysis:run"), Map.of("scope", ""),
                Map.of("scope", List.of("reference:read", "analysis:run")), Map.of("scope", List.of(1)),
                Map.of("scope", List.of("")), Map.of("scope", List.of()),
                java.util.Collections.singletonMap("exp", null),
                java.util.Collections.singletonMap("aud", null),
                java.util.Collections.singletonMap("connection_id", null),
                Map.of("exp", Date.from(Instant.now().minusSeconds(120))))) {
            assertThat(request("/mcp", token(KEY, claims), null).statusCode()).as("claims %s", claims).isEqualTo(401);
        }
        assertThat(request("/mcp", token(key("unknown-key"), Map.of()), null).statusCode()).isEqualTo(401);
        assertThat(request("/mcp", token(key("current"), Map.of()), null).statusCode()).isEqualTo(401);
    }

    @Test
    void webCookieAndHmacCannotAuthenticateMcpAndMcpCannotManageConnections() throws Exception {
        String web = webToken();
        assertThat(request("/mcp", web, null).statusCode()).isEqualTo(401);
        assertThat(post(null, initialize(), "refresh_token=web-session").statusCode()).isEqualTo(401);
        String management = "/api/v1/me/mcp-connections";
        assertThat(request(management, null, null).statusCode()).isEqualTo(401);
        assertThat(request(management, token(KEY, Map.of()), null).statusCode()).isEqualTo(401);
        assertThat(request(management, web, null).statusCode()).isEqualTo(200);
    }

    private HttpResponse<String> request(String path, String token, String session) throws Exception {
        if (path.equals("/mcp")) return send(path, token, initialize(), null, session);
        return send(path, token, null, null, session);
    }

    private HttpResponse<String> post(String token, String body, String cookie) throws Exception {
        return send("/mcp", token, body, cookie, null);
    }

    private HttpResponse<String> send(String path, String token, String body, String cookie, String session) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        if (body == null) request.GET();
        else request.header("Content-Type", "application/json").header("Accept", "application/json, text/event-stream")
                .header("MCP-Protocol-Version", "2025-11-25").POST(HttpRequest.BodyPublishers.ofString(body));
        if (token != null) request.header("Authorization", "Bearer " + token);
        if (cookie != null) request.header("Cookie", cookie);
        if (session != null) request.header("Mcp-Session-Id", session);
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String initialize() {
        return "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{\"protocolVersion\":\"2025-11-25\",\"capabilities\":{},\"clientInfo\":{\"name\":\"security-test\",\"version\":\"1\"}}}";
    }

    private static McpConnectionService.ConnectionView active() {
        return new McpConnectionService.ConnectionView(CONNECTION, USER, "registered-id", FAMILY,
                Set.of("reference:read"), Instant.now(), Instant.now().plusSeconds(600));
    }

    private static String token(RSAKey signingKey, Map<String, Object> overrides) throws Exception {
        var now = Instant.now();
        var claims = new JWTClaimsSet.Builder().issuer(ISSUER).audience(RESOURCE).subject(USER.toString())
                .issueTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(600)))
                .jwtID(UUID.randomUUID().toString()).claim("client_id", "installed-client")
                .claim("authorization_id", FAMILY).claim("connection_id", CONNECTION.toString()).claim("scope", Set.of("reference:read"));
        overrides.forEach(claims::claim);
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(signingKey.getKeyID()).build(), claims.build());
        jwt.sign(new RSASSASigner(signingKey));
        return jwt.serialize();
    }

    private static String webToken() {
        var now = Instant.now();
        return Jwts.builder().subject(USER.toString()).issuer("https://web.example.test")
                .audience().add("bukae-api").and().issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(600)))
                .signWith(Keys.hmacShaKeyFor(Base64.getDecoder().decode(McpSecurityIntegrationTest.SECRET)), Jwts.SIG.HS256).compact();
    }

    private static RSAKey key(String kid) {
        try { return new RSAKeyGenerator(2048).keyID(kid).generate(); }
        catch (Exception error) { throw new IllegalStateException(error); }
    }

    @Configuration(proxyBeanMethods = false)
    @Import({McpConfig.class, SecurityConfig.class, JwtAuthenticationEntryPoint.class,
            JwtAccessDeniedHandler.class, McpConnectionController.class})
    @ImportAutoConfiguration({ServletWebServerFactoryAutoConfiguration.class,
            DispatcherServletAutoConfiguration.class, WebMvcAutoConfiguration.class, JacksonAutoConfiguration.class,
            PropertyPlaceholderAutoConfiguration.class, SecurityAutoConfiguration.class,
            SecurityFilterAutoConfiguration.class, OAuth2ClientAutoConfiguration.class})
    static class Application {
        @Bean
        JWKSource<SecurityContext> mcpJwkSource() {
            return new ImmutableJWKSet<>(new JWKSet(List.of(KEY, PREVIOUS_KEY.toPublicJWK())));
        }
    }
}
