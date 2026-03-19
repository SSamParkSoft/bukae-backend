package com.java.bukae.project.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.config.RateLimitConfig;
import com.java.bukae.config.SecurityConfig;
import com.java.bukae.project.dto.request.RequestBriefRevisionRequest;
import com.java.bukae.project.dto.response.BriefDetailResponse;
import com.java.bukae.project.dto.response.BriefSummaryResponse;
import com.java.bukae.project.service.ProjectBriefService;
import com.java.bukae.security.handler.OAuth2AuthenticationFailureHandler;
import com.java.bukae.security.handler.OAuth2AuthenticationSuccessHandler;
import com.java.bukae.security.jwt.JwtAccessDeniedHandler;
import com.java.bukae.security.jwt.JwtAuthenticationEntryPoint;
import com.java.bukae.security.jwt.JwtAuthenticationFilter;
import com.java.bukae.security.jwt.JwtTokenProvider;
import com.java.bukae.security.oauth.CustomOAuth2UserService;
import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.security.repository.HttpCookieOAuth2AuthorizationRequestRepository;
import io.github.bucket4j.Bucket;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ProjectBriefController.class)
@Import({ SecurityConfig.class, JwtAuthenticationFilter.class })
@TestPropertySource(properties = {
        "spring.security.oauth2.client.registration.google.client-id=dummy",
        "spring.security.oauth2.client.registration.google.client-secret=dummy",
        "app.cors.allowed-origins=http://localhost:3000"
})
class ProjectBriefControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private ProjectBriefService projectBriefService;

    @MockitoBean
    private JwtAuthenticationEntryPoint jwtAuthenticationEntryPoint;
    @MockitoBean
    private JwtAccessDeniedHandler jwtAccessDeniedHandler;
    @MockitoBean
    private CustomOAuth2UserService customOAuth2UserService;
    @MockitoBean
    private OAuth2AuthenticationSuccessHandler oAuth2SuccessHandler;
    @MockitoBean
    private OAuth2AuthenticationFailureHandler oAuth2FailureHandler;
    @MockitoBean
    private HttpCookieOAuth2AuthorizationRequestRepository httpCookieOAuth2AuthorizationRequestRepository;
    @MockitoBean
    private JwtTokenProvider jwtTokenProvider;
    @MockitoBean
    private org.springframework.security.oauth2.client.registration.ClientRegistrationRepository clientRegistrationRepository;
    @MockitoBean
    private RateLimitConfig rateLimitConfig;
    @MockitoBean
    private com.java.bukae.common.notification.SlackWebhookService slackWebhookService;

    @BeforeEach
    void setUp() throws Exception {
        Bucket mockBucket = Mockito.mock(Bucket.class);
        given(mockBucket.tryConsume(1)).willReturn(true);
        given(rateLimitConfig.resolveBucket()).willReturn(mockBucket);

        willAnswer(invocation -> {
            HttpServletResponse response = invocation.getArgument(1);
            response.sendError(HttpServletResponse.SC_UNAUTHORIZED);
            return null;
        }).given(jwtAuthenticationEntryPoint).commence(any(), any(), any());

        willAnswer(invocation -> {
            HttpServletResponse response = invocation.getArgument(1);
            response.sendError(HttpServletResponse.SC_FORBIDDEN);
            return null;
        }).given(jwtAccessDeniedHandler).handle(any(), any(), any());
    }

    @Test
    @DisplayName("brief 목록 API는 브리프 요약 배열을 반환해야 한다")
    void getBriefs_shouldReturnBriefSummaries() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com", Collections.emptyList());

        given(projectBriefService.getBriefs(projectId, userId)).willReturn(List.of(
                new BriefSummaryResponse(
                        UUID.randomUUID(),
                        2,
                        "REVIEW_READY",
                        "temporal_planning",
                        "테스트 브리프",
                        "planning 요약",
                        null,
                        LocalDateTime.now(),
                        LocalDateTime.now()
                )
        ));

        mockMvc.perform(get("/api/v1/projects/{projectId}/briefs", projectId)
                        .with(Objects.requireNonNull(SecurityMockMvcRequestPostProcessors.authentication(
                                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities())))))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("REVIEW_READY"))
                .andExpect(jsonPath("$[0].title").value("테스트 브리프"));
    }

    @Test
    @DisplayName("브리프 수정 요청 API는 최신 상태를 반환해야 한다")
    void requestRevision_shouldReturnBriefDetail() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID briefVersionId = UUID.randomUUID();
        UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com", Collections.emptyList());

        given(projectBriefService.requestRevision(eq(projectId), eq(briefVersionId), eq(userId), any(RequestBriefRevisionRequest.class)))
                .willReturn(new BriefDetailResponse(
                        projectId,
                        briefVersionId,
                        1,
                        "REVIEW_READY",
                        "temporal_planning",
                        "테스트 브리프",
                        java.util.Map.of("hook_direction", "문제 제기형"),
                        java.util.Map.of(),
                        java.util.Map.of(),
                        "planning 요약",
                        null,
                        null,
                        "PLANNING_IN_PROGRESS",
                        "PLANNING",
                        LocalDateTime.now(),
                        LocalDateTime.now()
                ));

        mockMvc.perform(post("/api/v1/projects/{projectId}/briefs/{briefVersionId}/revise", projectId, briefVersionId)
                        .with(Objects.requireNonNull(SecurityMockMvcRequestPostProcessors.authentication(
                                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()))))
                        .with(csrf())
                        .contentType("application/json")
                        .content(objectMapper.writeValueAsString(new RequestBriefRevisionRequest("CTA를 더 직접적으로 바꿔줘"))))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.projectStatus").value("PLANNING_IN_PROGRESS"))
                .andExpect(jsonPath("$.briefVersionId").value(briefVersionId.toString()));
    }
}
