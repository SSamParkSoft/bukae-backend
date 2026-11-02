package com.java.bukae.security.mcp;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.service.auth.RefreshSessionService;

import jakarta.servlet.http.Cookie;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.server.authorization.*;
import org.springframework.security.oauth2.server.authorization.client.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.*;

class McpBrowserFlowTest {
    private final RegisteredClient client =
            RegisteredClient.withId("registered")
                    .clientId("client")
                    .clientSecret("{noop}fixture")
                    .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                    .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                    .redirectUri("https://client.example/callback")
                    .scope("reference:read")
                    .build();
    private final RefreshSessionService sessions = mock(RefreshSessionService.class);
    private final UserRepository users = mock(UserRepository.class);
    private final McpBrowserFlowService flows =
            new McpBrowserFlowService(
                    "https://api.example/mcp",
                    new InMemoryRegisteredClientRepository(client),
                    new InMemoryOAuth2AuthorizationService(),
                    sessions,
                    users);

    @org.junit.jupiter.api.BeforeEach
    void serverContext() {
        org.springframework.security.oauth2.server.authorization.context
                .AuthorizationServerContextHolder.setContext(
                new org.springframework.security.oauth2.server.authorization.context
                        .AuthorizationServerContext() {
                    public String getIssuer() {
                        return "https://api.example";
                    }

                    public org.springframework.security.oauth2.server.authorization.settings
                                    .AuthorizationServerSettings
                            getAuthorizationServerSettings() {
                        return org.springframework.security.oauth2.server.authorization.settings
                                .AuthorizationServerSettings.builder()
                                .issuer(getIssuer())
                                .build();
                    }
                });
    }

    @org.junit.jupiter.api.AfterEach
    void clearContext() {
        org.springframework.security.oauth2.server.authorization.context
                .AuthorizationServerContextHolder.resetContext();
    }

    @Test
    void loginReturnIsSessionAndProviderStateBoundAndNeverUsesExternalReturnTo() throws Exception {
        var request = request();
        flows.capture(request, Optional.empty());
        var response = new MockHttpServletResponse();
        flows.startLogin(request, response);
        assertThat(response.getRedirectedUrl())
                .startsWith("/oauth2/authorization/google?mcp_flow=")
                .doesNotContain("client.example");
        request.addParameter("mcp_flow", flows.requireFlow(request).id.toString());
        var google =
                OAuth2AuthorizationRequest.authorizationCode()
                        .authorizationUri("https://accounts.example/authorize")
                        .clientId("google-client")
                        .redirectUri("https://api.example/login/oauth2/code/google")
                        .state("provider-state")
                        .build();
        flows.bindGoogleAuthorization(request, google);
        request.setParameter("state", "provider-state");
        flows.markGoogleCallback(request, google);
        assertThat(flows.isBoundGoogleCallback(request)).isTrue();
        UUID userId = UUID.randomUUID();
        assertThat(flows.completeGoogleLogin(request, userId)).isEqualTo("/mcp-auth/resume");
        var user = mock(User.class);
        when(user.getId()).thenReturn(userId);
        when(user.getStatus()).thenReturn(UserStatus.ACTIVE);
        when(user.getProfileImageUrl()).thenReturn("https://images.example.test/avatar.png");
        when(users.findById(userId)).thenReturn(Optional.of(user));
        when(sessions.findActiveUserId("web-session")).thenReturn(Optional.of(userId));
        request.setCookies(new Cookie("refresh_token", "web-session"));
        assertThat(flows.browserUser(request).orElseThrow().profileImageUrl())
                .isEqualTo("https://images.example.test/avatar.png");
        assertThat(flows.resume(request))
                .startsWith("/oauth2/authorize?")
                .doesNotContain("returnTo");
        flows.requireFlow(request).expiresAt = Instant.now().minusSeconds(1);
        assertThatThrownBy(() -> flows.resume(request)).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void anotherTabInvalidatesPriorGoogleBindingAndBadResourceNeverCreatesFlow() {
        var request = request();
        flows.capture(request, Optional.empty());
        UUID first = flows.requireFlow(request).id;
        flows.capture(request, Optional.empty());
        assertThat(flows.requireFlow(request).id).isNotEqualTo(first);
        var invalid = request();
        invalid.setParameter("resource", "https://other.example/mcp");
        invalid.setQueryString(
                invalid.getQueryString()
                        .replace(
                                "https%3A%2F%2Fapi.example%2Fmcp",
                                "https%3A%2F%2Fother.example%2Fmcp"));
        assertThatThrownBy(() -> flows.capture(invalid, Optional.empty()))
                .isInstanceOf(OAuth2AuthenticationException.class);
        assertThat(invalid.getSession(false)).isNull();
    }

    @Test
    void signedGoogleRequestCookieAndFailureHandlerCannotRestoreWrongState() throws Exception {
        var initial = request();
        flows.capture(initial, Optional.empty());
        initial.setParameter("mcp_flow", flows.requireFlow(initial).id.toString());
        var repository =
                new com.java.bukae.security.repository
                        .HttpCookieOAuth2AuthorizationRequestRepository(
                        new com.java.bukae.security.repository
                                .OAuth2AuthorizationRequestCookieCodec(
                                new com.fasterxml.jackson.databind.ObjectMapper()
                                        .findAndRegisterModules(),
                                "fixture-signing-secret"));
        org.springframework.test.util.ReflectionTestUtils.setField(
                repository, "mcpBrowserFlows", flows);
        var provider =
                OAuth2AuthorizationRequest.authorizationCode()
                        .authorizationUri("https://provider.fixture/authorize")
                        .clientId("google-fixture")
                        .redirectUri("https://api.example/login/oauth2/code/google")
                        .state("provider-state")
                        .build();
        var saved = new MockHttpServletResponse();
        repository.saveAuthorizationRequest(provider, initial, saved);
        String header =
                saved.getHeaders("Set-Cookie").stream()
                        .filter(value -> value.startsWith("oauth2_auth_request="))
                        .findFirst()
                        .orElseThrow();
        String value = header.substring("oauth2_auth_request=".length(), header.indexOf(';'));
        var callback = new MockHttpServletRequest("GET", "/login/oauth2/code/google");
        callback.setSession(initial.getSession());
        callback.setParameter("state", "wrong-provider-state");
        callback.setCookies(new Cookie("oauth2_auth_request", value));
        assertThat(repository.removeAuthorizationRequest(callback, new MockHttpServletResponse()))
                .isNotNull();
        assertThat(flows.isBoundGoogleCallback(callback)).isFalse();
        callback.setParameter("state", "provider-state");
        callback.setCookies(new Cookie("oauth2_auth_request", value + "tampered"));
        assertThat(repository.removeAuthorizationRequest(callback, new MockHttpServletResponse()))
                .isNull();
        assertThat(flows.isBoundGoogleCallback(callback)).isFalse();
        callback.setCookies(new Cookie("oauth2_auth_request", value));
        repository.removeAuthorizationRequest(callback, new MockHttpServletResponse());
        var handler =
                new com.java.bukae.security.handler.OAuth2AuthenticationFailureHandler(
                        repository,
                        new com.java.bukae.security.oauth.OAuthRedirectValidator(
                                List.of("https://frontend.fixture/oauth/finalize")));
        org.springframework.test.util.ReflectionTestUtils.setField(
                handler, "mcpBrowserFlows", flows);
        var failed = new MockHttpServletResponse();
        handler.onAuthenticationFailure(
                callback, failed, new OAuth2AuthenticationException("access_denied"));
        assertThat(failed.getRedirectedUrl()).isEqualTo("/mcp-auth/resume?error=login_failed");
        assertThatThrownBy(() -> flows.requireFlow(callback))
                .isInstanceOf(ResponseStatusException.class);
    }

    private MockHttpServletRequest request() {
        var request = new MockHttpServletRequest("GET", "/oauth2/authorize");
        var values = new LinkedHashMap<String, String>();
        values.put("response_type", "code");
        values.put("client_id", "client");
        values.put("redirect_uri", "https://client.example/callback");
        values.put("scope", "reference:read");
        values.put("state", "client-state");
        values.put("resource", "https://api.example/mcp");
        values.put("code_challenge", "a".repeat(43));
        values.put("code_challenge_method", "S256");
        var query = new ArrayList<String>();
        values.forEach(
                (key, value) -> {
                    request.addParameter(key, value);
                    query.add(
                            key
                                    + "="
                                    + java.net.URLEncoder.encode(
                                            value, java.nio.charset.StandardCharsets.UTF_8));
                });
        request.setQueryString(String.join("&", query));
        return request;
    }
}
