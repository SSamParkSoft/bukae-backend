package com.java.bukae.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.dto.response.ReferenceAnalysisHistoryPageResponse;
import com.java.bukae.project.dto.response.ReferenceAnalysisResponse;
import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import com.java.bukae.project.entity.CommonReferenceAnalysisStatus;
import com.java.bukae.project.ideation.ReferenceIdeationHistoryResponse;
import com.java.bukae.project.ideation.ReferenceIdeationResponse;
import com.java.bukae.project.ideation.ReferenceIdeationService;
import com.java.bukae.project.service.ReferenceIntelligenceService;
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
import org.springframework.boot.autoconfigure.validation.ValidationAutoConfiguration;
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
import java.nio.charset.StandardCharsets;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

/** 실제 Tomcat/production resource·web 체인. DB 상태만 대체하며 JWT decoder/filter는 그대로 실행한다. */
@SpringBootTest(classes = McpResourceSecurityHarness.Application.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"app.mcp.enabled=true", "app.mcp.auth.enabled=true",
                "app.mcp.auth.issuer=https://api.example.test", "app.mcp.auth.resource=https://api.example.test/mcp",
                "app.cors.allowed-origins=http://localhost:3000", "app.jwt.issuer=https://web.example.test",
                "app.jwt.audience=bukae-api", "app.jwt.secret=" + McpSecurityIntegrationTest.SECRET,
                "app.rate-limit.capacity=10000", "app.rate-limit.refill-tokens-per-second=10000"})
abstract class McpResourceSecurityHarness {
    static final String ISSUER = "https://api.example.test";
    static final String RESOURCE = ISSUER + "/mcp";
    static final String FAMILY = "immutable-authorization-family";
    static final UUID USER = UUID.randomUUID();
    static final UUID CONNECTION = UUID.randomUUID();
    static final RSAKey KEY = key("current");
    static final RSAKey PREVIOUS_KEY = key("previous");
    private final HttpClient http = HttpClient.newHttpClient();
    @LocalServerPort int port;
    @Autowired McpStatelessSyncServer server;
    @Autowired ObjectMapper mapper;
    @MockitoBean ReferenceIntelligenceService analyses;
    @MockitoBean ReferenceIdeationService ideations;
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

    HttpResponse<String> request(String path, String token, String session) throws Exception {
        if (path.equals("/mcp")) return send(path, token, initialize(), null, session);
        return send(path, token, null, null, session);
    }

    HttpResponse<String> post(String token, String body, String cookie) throws Exception {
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

    static String initialize() {
        return "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{\"protocolVersion\":\"2025-11-25\",\"capabilities\":{},\"clientInfo\":{\"name\":\"security-test\",\"version\":\"1\"}}}";
    }

    static McpConnectionService.ConnectionView active() {
        return new McpConnectionService.ConnectionView(CONNECTION, USER, "registered-id", FAMILY,
                Set.of("reference:read"), Instant.now(), Instant.now().plusSeconds(600));
    }

    static String token(RSAKey signingKey, Map<String, Object> overrides) throws Exception {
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

    static String webToken() {
        var now = Instant.now();
        return Jwts.builder().subject(USER.toString()).issuer("https://web.example.test")
                .audience().add("bukae-api").and().issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(600)))
                .signWith(Keys.hmacShaKeyFor(Base64.getDecoder().decode(McpSecurityIntegrationTest.SECRET)), Jwts.SIG.HS256).compact();
    }

    static RSAKey key(String kid) {
        try { return new RSAKeyGenerator(2048).keyID(kid).generate(); }
        catch (Exception error) { throw new IllegalStateException(error); }
    }

    @Configuration(proxyBeanMethods = false)
    @Import({McpConfig.class, RateLimitConfig.class, SecurityConfig.class, JwtAuthenticationEntryPoint.class,
            JwtAccessDeniedHandler.class, McpConnectionController.class,
            com.java.bukae.project.service.ReferencePlanningGuideService.class})
    @ImportAutoConfiguration({ServletWebServerFactoryAutoConfiguration.class,
            DispatcherServletAutoConfiguration.class, WebMvcAutoConfiguration.class, JacksonAutoConfiguration.class,
            PropertyPlaceholderAutoConfiguration.class, SecurityAutoConfiguration.class,
            SecurityFilterAutoConfiguration.class, OAuth2ClientAutoConfiguration.class,
            ValidationAutoConfiguration.class})
    static class Application {
        @Bean
        JWKSource<SecurityContext> mcpJwkSource() {
            return new ImmutableJWKSet<>(new JWKSet(List.of(KEY, PREVIOUS_KEY.toPublicJWK())));
        }
    }
}

@org.springframework.test.context.TestPropertySource(properties = "app.mcp.ideation-read-enabled=true")
class McpResourceSecurityIntegrationTest extends McpResourceSecurityHarness {
    @Test
    void challengeMetadataAndRealStatelessProtocolAdvertiseOnlyFourReadTools() throws Exception {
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
        assertThat(server.listTools()).hasSize(5);
        var tools = post(token, "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\",\"params\":{}}", null);
        assertThat(tools.statusCode()).isEqualTo(200);
        assertThat(mapper.readTree(tools.body()).path("result").path("tools").findValuesAsText("name"))
                .containsExactlyInAnyOrder("list_reference_analyses", "get_reference_analysis",
                        "list_reference_ideations", "get_reference_ideation", "get_reference_planning_guide");
        assertThat(tools.body()).doesNotContain("create_reference", "userId");
        verifyNoInteractions(analyses, ideations);
    }

    @Test
    void planningGuideUsesVerifiedOwnerAndCanonicalResourceWithoutArtifactMutation() throws Exception {
        UUID id = UUID.randomUUID();
        given(analyses.getIndividual(USER, id)).willReturn(new ReferenceAnalysisResponse(
                ReferenceAnalysisResponse.SCHEMA_VERSION, id, null, null, null, null, null,
                null, null, ReferenceAnalysisStatus.COMPLETED, null,
                Map.of("schemaVersion", "reference_analysis.v3"), null, null, true, true));
        var response = post(token(KEY, Map.of()), mapper.writeValueAsString(Map.of("jsonrpc", "2.0", "id", 8,
                "method", "tools/call", "params", Map.of("name", "get_reference_planning_guide",
                        "arguments", Map.of("analysisId", id.toString())))), null);
        assertThat(response.statusCode()).isEqualTo(200);
        var result = mapper.readTree(response.body()).path("result");
        assertThat(result.path("isError").asBoolean()).isFalse();
        var data = result.path("structuredContent").path("data");
        assertThat(data.path("referenceAnalysisId").asText()).isEqualTo(id.toString());
        assertThat(data.path("version").asText()).isEqualTo("reference-analysis-planning-guide.v1");
        assertThat(data.path("instructions").asText()).isEqualTo(new org.springframework.core.io.ClassPathResource(
                "prompts/reference-analysis-planning-guide.v1.md").getContentAsString(StandardCharsets.UTF_8).stripTrailing());
        verify(analyses).getIndividual(USER, id);
        verifyNoMoreInteractions(analyses);
    }

    @Test
    void realToolCallsCarryVerifiedOwnerAcrossSdkBoundaryAndOnlyInvokeReadServices() throws Exception {
        UUID analysisId = UUID.randomUUID(), ideationId = UUID.randomUUID();
        given(analyses.history(USER, 0, 20, null, "CREATED_AT_DESC", null, null))
                .willReturn(new ReferenceAnalysisHistoryPageResponse(List.of(), 0, 20, 0, 0, false, false));
        given(analyses.getIndividual(USER, analysisId)).willReturn(new ReferenceAnalysisResponse(
                ReferenceAnalysisResponse.SCHEMA_VERSION, analysisId, UUID.randomUUID(),
                "https://example.test/video", "YOUTUBE", "video", null, "분석", null,
                ReferenceAnalysisStatus.QUEUED, null, null, null, null));
        given(ideations.listOwned(USER, 20, 0)).willReturn(new ReferenceIdeationHistoryResponse(
                ReferenceIdeationHistoryResponse.SCHEMA_VERSION, List.of(), 20, 0, false));
        given(ideations.getOwned(USER, ideationId)).willReturn(new ReferenceIdeationResponse(
                ReferenceIdeationResponse.SCHEMA_VERSION, ideationId, List.of(), List.of(),
                CommonReferenceAnalysisStatus.QUEUED, null, null, false, false, null, null));

        String token = token(KEY, Map.of());
        for (var call : List.of(
                toolCall("list_reference_analyses", Map.of()),
                toolCall("get_reference_analysis", Map.of("analysisId", analysisId.toString())),
                toolCall("list_reference_ideations", Map.of()),
                toolCall("get_reference_ideation", Map.of("ideationId", ideationId.toString())))) {
            var response = post(token, call, null);
            assertThat(response.statusCode()).isEqualTo(200);
            var result = mapper.readTree(response.body());
            assertThat(result.has("error")).as(response.body()).isFalse();
            assertThat(result.path("result").path("isError").asBoolean()).as(response.body()).isFalse();
            assertThat(result.path("result").has("structuredContent")).isTrue();
        }
        verify(analyses).history(USER, 0, 20, null, "CREATED_AT_DESC", null, null);
        verify(analyses).getIndividual(USER, analysisId);
        verify(ideations).listOwned(USER, 20, 0);
        verify(ideations).getOwned(USER, ideationId);
        verifyNoMoreInteractions(analyses, ideations);
    }

    @Test
    void toolCallsCannotSupplyAnOwnerAndRevokedTokensCannotReachServices() throws Exception {
        String token = token(KEY, Map.of());
        var forged = post(token, toolCall("list_reference_analyses",
                Map.of("userId", UUID.randomUUID().toString())), null);
        assertThat(forged.statusCode()).isEqualTo(200);
        var body = mapper.readTree(forged.body());
        assertThat(body.has("error") || body.path("result").path("isError").asBoolean()).isTrue();
        given(connections.findActiveFamily(FAMILY)).willReturn(null);
        assertThat(post(token, toolCall("list_reference_analyses", Map.of()), null).statusCode()).isEqualTo(401);
        verifyNoInteractions(analyses, ideations);
    }

    @Test
    void missingOrForeignResourceProducesOnlySafePublicFailure() throws Exception {
        UUID foreignId = UUID.randomUUID();
        given(analyses.getIndividual(USER, foreignId))
                .willThrow(new BusinessException(ErrorCode.NOT_FOUND, "private storage path and owner"));
        var response = post(token(KEY, Map.of()),
                toolCall("get_reference_analysis", Map.of("analysisId", foreignId.toString())), null);
        assertThat(response.statusCode()).isEqualTo(200);
        var result = mapper.readTree(response.body()).path("result");
        assertThat(result.path("isError").asBoolean()).isTrue();
        assertThat(result.path("structuredContent").path("code").asText()).isEqualTo(ErrorCode.NOT_FOUND.getCode());
        assertThat(response.body()).doesNotContain("private storage path and owner");
        verify(analyses).getIndividual(USER, foreignId);
        verifyNoMoreInteractions(analyses, ideations);
    }

    private String toolCall(String name, Map<String, Object> arguments) throws Exception {
        return mapper.writeValueAsString(Map.of("jsonrpc", "2.0", "id", 3, "method", "tools/call",
                "params", Map.of("name", name, "arguments", arguments)));
    }

    @Test
    void optionalToolArgumentsCanBeOmittedForDefaultListQueries() throws Exception {
        given(analyses.history(USER, 0, 20, null, "CREATED_AT_DESC", null, null))
                .willReturn(new ReferenceAnalysisHistoryPageResponse(List.of(), 0, 20, 0, 0, false, false));
        given(ideations.listOwned(USER, 20, 0)).willReturn(new ReferenceIdeationHistoryResponse(
                ReferenceIdeationHistoryResponse.SCHEMA_VERSION, List.of(), 20, 0, false));
        for (String tool : List.of("list_reference_analyses", "list_reference_ideations")) {
            String request = mapper.writeValueAsString(Map.of("jsonrpc", "2.0", "id", 4,
                    "method", "tools/call", "params", Map.of("name", tool)));
            var response = post(token(KEY, Map.of()), request, null);
            assertThat(response.statusCode()).isEqualTo(200);
            var result = mapper.readTree(response.body()).path("result");
            assertThat(result.path("isError").asBoolean()).as(response.body()).isFalse();
            assertThat(result.path("structuredContent").path("data").path("items").isArray()).isTrue();
        }
        verify(analyses).history(USER, 0, 20, null, "CREATED_AT_DESC", null, null);
        verify(ideations).listOwned(USER, 20, 0);
        verifyNoMoreInteractions(analyses, ideations);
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
    void previouslyGrantedCreateScopesStillAuthenticateWhenCreatePublicationIsOff() throws Exception {
        given(clients.findById("registered-id")).willReturn(RegisteredClient.withId("registered-id")
                .clientId("installed-client").authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("https://client.example.test/callback").scope("reference:read").scope("reference:create").build());
        given(connections.findActiveFamily(FAMILY)).willReturn(new McpConnectionService.ConnectionView(
                CONNECTION, USER, "registered-id", FAMILY, Set.of("reference:read", "reference:create"),
                Instant.now(), Instant.now().plusSeconds(600)));
        assertThat(request("/mcp", token(KEY, Map.of("scope", List.of("reference:read", "reference:create"))), null)
                .statusCode()).isEqualTo(200);
        assertThat(request("/mcp", token(KEY, Map.of("scope", "reference:create")), null).statusCode()).isEqualTo(401);
        given(connections.findActiveFamily(FAMILY)).willReturn(active());
        assertThat(request("/mcp", token(KEY, Map.of("scope", List.of("reference:read", "reference:create"))), null)
                .statusCode()).isEqualTo(401);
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


}

class McpIdeationReadPausedIntegrationTest extends McpResourceSecurityHarness {
    @Test
    void defaultPauseAdvertisesOnlyAnalysisAndRejectsCachedIdeationCalls() throws Exception {
        String token = token(KEY, Map.of());
        var tools = post(token, "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\",\"params\":{}}", null);
        assertThat(tools.statusCode()).isEqualTo(200);
        assertThat(mapper.readTree(tools.body()).path("result").path("tools").findValuesAsText("name"))
                .containsExactlyInAnyOrder("list_reference_analyses", "get_reference_analysis", "get_reference_planning_guide");
        assertThat(server.listTools()).hasSize(3);
        for (String name : List.of("list_reference_ideations", "get_reference_ideation")) {
            var response = post(token, mapper.writeValueAsString(Map.of("jsonrpc", "2.0", "id", 3,
                    "method", "tools/call", "params", Map.of("name", name,
                    "arguments", name.startsWith("get_") ? Map.of("ideationId", UUID.randomUUID().toString()) : Map.of()))), null);
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(mapper.readTree(response.body()).path("error").path("code").asInt()).isEqualTo(-32602);
            assertThat(mapper.readTree(response.body()).path("error").path("message").asText()).startsWith("Unknown tool:");
        }
        verifyNoInteractions(analyses, ideations);
    }
}
