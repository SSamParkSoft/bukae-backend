package com.java.bukae.config;

import com.java.bukae.user.service.auth.McpConnectionService;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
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
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;

/** 실제 servlet 등록 순서가 JWT converter의 DB 접근보다 먼저 요청을 거부하는지 검증한다. */
@SpringBootTest(classes = McpPreauthenticationLimitIntegrationTest.Application.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"app.mcp.auth.enabled=true", "app.mcp.auth.issuer=https://api.example.test",
                "app.mcp.auth.resource=https://api.example.test/mcp"})
class McpPreauthenticationLimitIntegrationTest {
    private static final com.nimbusds.jose.jwk.RSAKey KEY = key();
    @LocalServerPort int port;
    @MockitoBean McpConnectionService connections;
    @MockitoBean RegisteredClientRepository clients;

    @Test
    void rejectsBeforeValidJwtCanReachConnectionDatabase() throws Exception {
        var http = HttpClient.newHttpClient();
        var uri = URI.create("http://localhost:" + port + "/mcp");
        assertThat(http.send(HttpRequest.newBuilder(uri).build(), HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(401);
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(KEY.getKeyID()).build(),
                new JWTClaimsSet.Builder().issuer("https://api.example.test").audience("https://api.example.test/mcp")
                        .subject(UUID.randomUUID().toString()).expirationTime(Date.from(Instant.now().plusSeconds(600)))
                        .claim("scope", "reference:read").claim("client_id", "client")
                        .claim("authorization_id", "family").claim("connection_id", UUID.randomUUID().toString()).build());
        jwt.sign(new RSASSASigner(KEY));
        var rejected = http.send(HttpRequest.newBuilder(uri).header("Authorization", "Bearer " + jwt.serialize()).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(rejected.statusCode()).isEqualTo(429);
        assertThat(rejected.headers().firstValue("Retry-After")).contains("1");
        assertThat(rejected.body().length()).isLessThan(256);
        verifyNoInteractions(connections, clients);
    }

    private static com.nimbusds.jose.jwk.RSAKey key() {
        try { return new RSAKeyGenerator(2048).keyID("test").generate(); }
        catch (Exception failure) { throw new IllegalStateException(failure); }
    }

    @Configuration(proxyBeanMethods = false)
    @Import(McpResourceSecurityConfig.class)
    @ImportAutoConfiguration({ServletWebServerFactoryAutoConfiguration.class, DispatcherServletAutoConfiguration.class,
            WebMvcAutoConfiguration.class, PropertyPlaceholderAutoConfiguration.class,
            SecurityAutoConfiguration.class, SecurityFilterAutoConfiguration.class})
    static class Application {
        @Bean RateLimitConfig rateLimitConfig() { return new RateLimitConfig(1, 1); }
        @Bean JWKSource<SecurityContext> mcpJwkSource() { return new ImmutableJWKSet<>(new JWKSet(KEY)); }
    }
}
