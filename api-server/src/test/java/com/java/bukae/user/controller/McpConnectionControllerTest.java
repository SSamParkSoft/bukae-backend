package com.java.bukae.user.controller;

import com.fasterxml.jackson.databind.SerializationFeature;
import com.java.bukae.common.notification.SlackWebhookService;
import com.java.bukae.exception.GlobalExceptionHandler;
import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.user.service.auth.McpConnectionService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** HTTP shape/owner 전달만 검증한다. 실제 웹/MCP 토큰 분리는 McpSecurityIntegrationTest의 책임이다. */
class McpConnectionControllerTest {
    private static final UUID USER_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID CONNECTION_ID = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private final McpConnectionService service = mock(McpConnectionService.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        var principal = UserPrincipal.createFromToken(USER_ID, "fixture@example.test",
                List.of(new SimpleGrantedAuthority("ROLE_USER")));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
        mvc = MockMvcBuilders.standaloneSetup(new McpConnectionController(service))
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .setControllerAdvice(new GlobalExceptionHandler(mock(SlackWebhookService.class)))
                .setMessageConverters(new MappingJackson2HttpMessageConverter(
                        Jackson2ObjectMapperBuilder.json()
                                .featuresToDisable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS).build()))
                .build();
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void listUsesAuthenticatedOwnerAndPublicFieldsOnly() throws Exception {
        when(service.listActive(USER_ID)).thenReturn(List.of(new McpConnectionService.ConnectionSummary(
                CONNECTION_ID, "테스트 앱", List.of("reference:read"), Instant.parse("2026-10-24T08:00:00Z"))));
        mvc.perform(get("/api/v1/me/mcp-connections").param("userId", UUID.randomUUID().toString()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().json("""
                        {"connections":[{"id":"22222222-2222-4222-8222-222222222222",
                        "clientName":"테스트 앱","scopes":["reference:read"],"connectedAt":"2026-10-24T08:00:00Z"}]}
                        """, org.springframework.test.json.JsonCompareMode.STRICT));
        verify(service).listActive(USER_ID);
    }

    @Test
    void noConnectionsReturnsEmptyArray() throws Exception {
        when(service.listActive(USER_ID)).thenReturn(List.of());
        mvc.perform(get("/api/v1/me/mcp-connections"))
                .andExpect(status().isOk()).andExpect(content().json("{\"connections\":[]}"));
    }

    @Test
    void ownedAndAlreadyRevokedConnectionsReturnNoContent() throws Exception {
        when(service.revokeOwned(USER_ID, CONNECTION_ID)).thenReturn(true);
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(delete("/api/v1/me/mcp-connections/{id}", CONNECTION_ID))
                    .andExpect(status().isNoContent()).andExpect(content().string(""));
        }
        verify(service, times(2)).revokeOwned(USER_ID, CONNECTION_ID);
    }

    @Test
    void foreignAndUnknownIdsShareNotFoundContract() throws Exception {
        for (UUID id : List.of(CONNECTION_ID, UUID.randomUUID())) {
            mvc.perform(delete("/api/v1/me/mcp-connections/{id}", id))
                    .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("C004"));
            verify(service).revokeOwned(USER_ID, id);
        }
    }
}
