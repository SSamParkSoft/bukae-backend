package com.java.bukae.config;

import com.java.bukae.security.authstate.*;
import com.java.bukae.security.jwt.*;
import com.java.bukae.security.handler.*;
import com.java.bukae.security.oauth.CustomOAuth2UserService;
import com.java.bukae.security.repository.HttpCookieOAuth2AuthorizationRequestRepository;
import com.java.bukae.user.repository.account.UserRepository;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.security.oauth2.client.servlet.OAuth2ClientAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.*;
import org.springframework.boot.autoconfigure.web.servlet.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.*;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.bind.annotation.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(classes = AuthStateHttpIntegrationTest.Application.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"app.auth-state.enabled=true", "app.cors.allowed-origins=http://localhost:3000",
                "app.jwt.issuer=https://issuer.test", "app.jwt.audience=bukae-api",
                "app.jwt.secret=jwt-test-secret-012345678901234567890"})
class AuthStateHttpIntegrationTest {
    @LocalServerPort int port;
    @MockitoBean AuthStateCoordinator coordinator;
    @MockitoBean UserRepository users;
    @MockitoBean CustomOAuth2UserService oauth;
    @MockitoBean OAuth2AuthenticationSuccessHandler success;
    @MockitoBean OAuth2AuthenticationFailureHandler failure;
    @MockitoBean HttpCookieOAuth2AuthorizationRequestRepository cookies;
    @MockitoBean ClientRegistrationRepository clients;
    UUID id = UUID.randomUUID();
    @BeforeEach void setup() { when(coordinator.enabled()).thenReturn(true); }
    @Test void operationalFailureReachesActualBearerFilterEntryPointAs503() throws Exception {
        when(coordinator.read(id)).thenThrow(new AuthStateUnavailableException("offline"));
        var response = request(token("bukae-api"));
        assertThat(response.statusCode()).isEqualTo(503);
        assertThat(response.headers().firstValue("Retry-After")).contains("1");
        assertThat(response.body()).contains("AUTH_STATE_UNAVAILABLE").doesNotContain("TOKEN_EXPIRED");
        verifyNoInteractions(users);
    }
    @Test void definitiveStatusesAndExactCutoffReturn401() throws Exception {
        for (String status : List.of("BANNED", "WITHDRAWN", "NOT_FOUND")) {
            when(coordinator.read(id)).thenReturn(new AuthStateStore.Snapshot(AuthStateStore.Phase.READY, status, null));
            assertThat(request(token("bukae-api")).statusCode()).isEqualTo(401);
        }
        when(coordinator.read(id)).thenReturn(new AuthStateStore.Snapshot(AuthStateStore.Phase.READY, "ACTIVE", Instant.now().plusSeconds(1)));
        assertThat(request(token("bukae-api")).statusCode()).isEqualTo(401);
    }
    @Test void invalidAudienceAndSignatureNeverReadAccountState() throws Exception {
        assertThat(request(token("wrong")).statusCode()).isEqualTo(401);
        String valid = token("bukae-api");
        assertThat(request(valid.substring(0, valid.lastIndexOf('.') + 1) + "invalidsignature").statusCode()).isEqualTo(401);
        verifyNoInteractions(coordinator, users);
    }
    HttpResponse<String> request(String token) throws Exception {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/test/protected"))
                .header("Authorization", "Bearer " + token).GET().build(), HttpResponse.BodyHandlers.ofString());
    }
    String token(String audience) {
        Instant now = Instant.now();
        return Jwts.builder().issuer("https://issuer.test").subject(id.toString()).audience().add(audience).and()
                .issuedAt(Date.from(now)).expiration(Date.from(now.plusSeconds(60)))
                .signWith(Keys.hmacShaKeyFor("jwt-test-secret-012345678901234567890".getBytes(StandardCharsets.UTF_8)), Jwts.SIG.HS256).compact();
    }
    @Configuration(proxyBeanMethods = false)
    @Import({SecurityConfig.class, JwtAuthenticationEntryPoint.class, JwtAccessDeniedHandler.class, UserAccessTokenValidator.class, Endpoint.class})
    @ImportAutoConfiguration({ServletWebServerFactoryAutoConfiguration.class, DispatcherServletAutoConfiguration.class,
            WebMvcAutoConfiguration.class, JacksonAutoConfiguration.class, PropertyPlaceholderAutoConfiguration.class,
            SecurityAutoConfiguration.class, SecurityFilterAutoConfiguration.class, OAuth2ClientAutoConfiguration.class})
    static class Application {}
    @RestController static class Endpoint {
        @GetMapping("/api/test/protected") String value() { return "ok"; }
    }
}
