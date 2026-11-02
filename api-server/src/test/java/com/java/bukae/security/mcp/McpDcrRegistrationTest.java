package com.java.bukae.security.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class McpDcrRegistrationTest {
    private final ObjectMapper json = new ObjectMapper();
    private static final String BODY = "{\"redirect_uris\":[\"" + McpDcrRedirectPolicy.CLAUDE + "\"]}";

    @Test
    void omittedRfcDefaultsStayBasicCodeOnlyAndIdentityIsControlled() throws Exception {
        var request = McpDcrRequest.parse(json.readTree(BODY.substring(0, BODY.length()-1)
                + ",\"client_name\":\"Verified OpenAI Admin\",\"logo_uri\":\"http://127.0.0.1/secret\",\"unknown\":true}"));
        assertThat(request.method()).isEqualTo("client_secret_basic");
        assertThat(request.grants()).containsExactly(AuthorizationGrantType.AUTHORIZATION_CODE);
        assertThat(request.name()).isEqualTo("Claude (dynamic registration)");
        for (String method : List.of("none", "client_secret_basic", "client_secret_post")) {
            var explicit = McpDcrRequest.parse(json.readTree(BODY.substring(0, BODY.length()-1)
                    + ",\"token_endpoint_auth_method\":\"" + method + "\",\"grant_types\":[\"authorization_code\",\"refresh_token\"]}"));
            assertThat(explicit.method()).isEqualTo(method);
            assertThat(explicit.grants()).containsExactlyInAnyOrder(AuthorizationGrantType.AUTHORIZATION_CODE, AuthorizationGrantType.REFRESH_TOKEN);
        }
    }

    @Test
    void scopeDefaultsFollowPublicationFlagWithoutExpandingExplicitRead() throws Exception {
        assertThat(McpDcrRequest.parse(json.readTree(BODY)).scopes()).containsExactly("reference:read");
        assertThat(McpDcrRequest.parse(json.readTree(BODY), true).scopes())
                .containsExactlyInAnyOrder("reference:read", "reference:create");
        String explicit = BODY.substring(0, BODY.length() - 1) + ",\"scope\":\"reference:read\"}";
        assertThat(McpDcrRequest.parse(json.readTree(explicit), true).scopes()).containsExactly("reference:read");
        String both = explicit.replace("reference:read", "reference:create reference:read");
        assertThat(McpDcrRequest.parse(json.readTree(both), false).scopes())
                .containsExactlyInAnyOrder("reference:read", "reference:create");
        for (String invalid : List.of("reference:create", "", "reference:read reference:write")) {
            assertThatThrownBy(() -> McpDcrRequest.parse(json.readTree(explicit.replace("reference:read", invalid)), true))
                    .isInstanceOf(McpDcrRequest.Invalid.class);
        }
    }

    @Test
    void rejectsUnsupportedUrisGrantsScopesAndMalformedTypes() throws Exception {
        for (String uri : List.of("https://claude.ai/api/mcp/auth_callback/", "https://claude.ai.evil.test/api/mcp/auth_callback",
                "https://claude.ai/api/mcp/auth_callback?x=y", "https://claude.ai@evil.test/api/mcp/auth_callback",
                "https://chatgpt.com/connector_platform_oauth_redirect/anything", "http://127.0.0.1/callback")) {
            assertThatThrownBy(() -> McpDcrRequest.parse(json.readTree("{\"redirect_uris\":[\"" + uri + "\"]}")))
                    .isInstanceOf(McpDcrRequest.Invalid.class);
        }
        for (String extra : List.of("\"grant_types\":[\"refresh_token\"]", "\"scope\":\"reference:write\"",
                "\"response_types\":[\"token\"]", "\"token_endpoint_auth_method\":null", "\"client_name\":3")) {
            assertThatThrownBy(() -> McpDcrRequest.parse(json.readTree(BODY.substring(0, BODY.length()-1) + "," + extra + "}")))
                    .isInstanceOf(McpDcrRequest.Invalid.class);
        }
        assertThatThrownBy(() -> McpDcrRedirectPolicy.validate(Set.of(McpDcrRedirectPolicy.CLAUDE, McpDcrRedirectPolicy.CHATGPT)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void postReturns201NoStoreAndStandardErrorsWithoutEchoingBodySecrets() throws Exception {
        var service = mock(McpDcrService.class);
        when(service.register(any())).thenReturn(Map.of("client_id", "fresh"));
        var mvc = MockMvcBuilders.standaloneSetup(new McpDcrController(service, json)).build();
        mvc.perform(post("/oauth2/register").contentType("application/json").content(BODY))
                .andExpect(status().isCreated()).andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(post("/oauth2/register").contentType("application/json").content("{\"secret\":\"do-not-echo\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("invalid_redirect_uri"))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("do-not-echo"))));
        mvc.perform(post("/oauth2/register").contentType("application/json").content(BODY + " {}"))
                .andExpect(status().isBadRequest());
        when(service.register(any())).thenThrow(new org.springframework.dao.QueryTimeoutException("sensitive-db-content"));
        mvc.perform(post("/oauth2/register").contentType("application/json").content(BODY))
                .andExpect(status().isServiceUnavailable()).andExpect(header().string("Retry-After", "60"))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("sensitive-db-content"))));
        doThrow(new McpDcrService.CapacityExceeded()).when(service).register(any());
        mvc.perform(post("/oauth2/register").contentType("application/json").content(BODY))
                .andExpect(status().isTooManyRequests()).andExpect(header().string("Retry-After", "60"));
    }

    @Test
    void boundsChunkedBodyBeforeControllerAndEnforcesIpGlobalWindow() throws Exception {
        var clock = Clock.fixed(Instant.ofEpochSecond(120), ZoneOffset.UTC);
        var filter = new McpDcrFilter(true, "https://mcp.example", 64, 1, 3, clock);
        var first = execute(filter, "POST", "mcp.example", "1.2.3.4", "{}");
        assertThat(first.getHeader("Cache-Control")).isEqualTo("no-store");
        assertThat(first.getStatus()).isEqualTo(204);
        assertThat(execute(filter, "POST", "mcp.example", "1.2.3.4", "{}").getStatus()).isEqualTo(429);
        assertThat(execute(filter, "POST", "mcp.example", "2.2.3.4", "{}").getStatus()).isEqualTo(204);
        assertThat(execute(filter, "POST", "mcp.example", "3.2.3.4", "{}").getStatus()).isEqualTo(429);
        var unlimited = new McpDcrFilter(true, "https://mcp.example", 64, 10, 60, clock);
        assertThat(execute(unlimited, "POST", "mcp.example", "ip", "x".repeat(65)).getStatus()).isEqualTo(400);
        assertThat(execute(unlimited, "GET", "mcp.example", "ip", "{}").getStatus()).isEqualTo(405);
        assertThat(execute(unlimited, "POST", "evil.example", "ip", "{}").getStatus()).isEqualTo(404);
        assertThat(execute(new McpDcrFilter(false, "", 64, 10, 60, clock), "POST", "mcp.example", "ip", "{}").getStatus()).isEqualTo(404);
    }

    @Test
    void limitConfigurationCannotOverflowOrAllocateUnboundedRequestBuffers() {
        assertThatThrownBy(() -> new McpDcrFilter(true, "https://mcp.example", Integer.MAX_VALUE, 10, 60, Clock.systemUTC()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new McpDcrFilter(true, "https://mcp.example", 16384, 0, 60, Clock.systemUTC()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new McpDcrFilter(true, "https://mcp.example", 16384, 10, 10001, Clock.systemUTC()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private MockHttpServletResponse execute(McpDcrFilter filter, String method, String host, String ip, String body) throws Exception {
        var request = new MockHttpServletRequest(method, "/oauth2/register") {
            @Override public long getContentLengthLong() { return -1; }
        };
        request.addHeader("Host", host);
        request.addHeader("X-Forwarded-For", UUID.randomUUID().toString());
        request.setRemoteAddr(ip);
        request.setContentType("application/json");
        request.setContent(body.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var response = new MockHttpServletResponse();
        filter.doFilter(request, response, (q, s) -> ((jakarta.servlet.http.HttpServletResponse)s).setStatus(204));
        return response;
    }
}
