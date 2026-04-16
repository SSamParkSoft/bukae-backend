package com.java.bukae.project.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.config.RateLimitConfig;
import com.java.bukae.config.SecurityConfig;
import com.java.bukae.project.dto.request.RequestPlanningRefreshRequest;
import com.java.bukae.project.dto.request.SubmitPlanningMessageRequest;
import com.java.bukae.project.dto.response.PlanningMessageResponse;
import com.java.bukae.project.dto.response.PlanningResponse;
import com.java.bukae.project.service.ProjectBenchmarkService;
import com.java.bukae.project.service.ProjectIntakeService;
import com.java.bukae.project.service.ProjectPlanningService;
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

import java.util.Collections;
import java.util.List;
import java.util.Map;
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

@WebMvcTest(ProjectWorkflowController.class)
@Import({ SecurityConfig.class, JwtAuthenticationFilter.class })
@TestPropertySource(properties = {
        "spring.security.oauth2.client.registration.google.client-id=dummy",
        "spring.security.oauth2.client.registration.google.client-secret=dummy",
        "app.cors.allowed-origins=http://localhost:3000"
})
class ProjectPlanningWorkflowControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private ProjectBenchmarkService projectBenchmarkService;

    @MockitoBean
    private ProjectIntakeService projectIntakeService;

    @MockitoBean
    private ProjectPlanningService projectPlanningService;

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
    @DisplayName("planning 조회 API는 세션과 candidate angles를 반환해야 한다")
    void getPlanning_shouldReturnPlanningState() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com", Collections.emptyList());

        given(projectPlanningService.getPlanning(projectId, userId))
                .willReturn(buildPlanningResponse(projectId, "WAITING_FOR_USER", "PLANNING_IN_PROGRESS"));

        mockMvc.perform(get("/api/v1/projects/{projectId}/planning", projectId)
                        .with(Objects.requireNonNull(SecurityMockMvcRequestPostProcessors.authentication(
                                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities())))))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.planningStatus").value("WAITING_FOR_USER"))
                .andExpect(jsonPath("$.candidateAngles[0].angle_id").value("angle_problem_first"))
                .andExpect(jsonPath("$.planningSurface.selection_profile").value("problem_first"))
                .andExpect(jsonPath("$.evaluationTrace.slot_coverage").value(0.9))
                .andExpect(jsonPath("$.latencyTrace.total_latency_ms").value(1400));
    }

    @Test
    @DisplayName("planning 메시지 제출 API는 brief review 준비 상태를 반환할 수 있어야 한다")
    void submitPlanningMessage_shouldReturnReadyForApproval() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com", Collections.emptyList());

        given(projectPlanningService.submitPlanningMessage(eq(projectId), eq(userId), any(SubmitPlanningMessageRequest.class)))
                .willReturn(buildPlanningResponse(projectId, "READY_FOR_APPROVAL", "BRIEF_REVIEW_READY"));

        mockMvc.perform(post("/api/v1/projects/{projectId}/planning/messages", projectId)
                        .with(Objects.requireNonNull(SecurityMockMvcRequestPostProcessors.authentication(
                                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()))))
                        .with(csrf())
                        .contentType("application/json")
                        .content(objectMapper.writeValueAsString(new SubmitPlanningMessageRequest("이대로 가자", "free_text"))))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.planningStatus").value("READY_FOR_APPROVAL"))
                .andExpect(jsonPath("$.readyForApproval").value(true))
                .andExpect(jsonPath("$.projectStatus").value("BRIEF_REVIEW_READY"));
    }

    @Test
    @DisplayName("planning refresh API는 새 옵션 세트를 반환해야 한다")
    void refreshPlanningOptions_shouldReturnRefreshedAngles() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com", Collections.emptyList());

        given(projectPlanningService.refreshPlanningOptions(eq(projectId), eq(userId), any(RequestPlanningRefreshRequest.class)))
                .willReturn(buildPlanningResponse(projectId, "WAITING_FOR_USER", "PLANNING_IN_PROGRESS"));

        mockMvc.perform(post("/api/v1/projects/{projectId}/planning/refresh-options", projectId)
                        .with(Objects.requireNonNull(SecurityMockMvcRequestPostProcessors.authentication(
                                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()))))
                        .with(csrf())
                        .contentType("application/json")
                        .content(objectMapper.writeValueAsString(new RequestPlanningRefreshRequest("more_options"))))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.candidateAngles[0].title").value("문제 제기 후 빠른 제품 노출형"))
                .andExpect(jsonPath("$.planningStatus").value("WAITING_FOR_USER"))
                .andExpect(jsonPath("$.planningSurface.selection_profile").value("problem_first"));
    }

    private PlanningResponse buildPlanningResponse(UUID projectId, String planningStatus, String projectStatus) {
        return new PlanningResponse(
                projectId,
                UUID.randomUUID(),
                planningStatus,
                "initial",
                "planning 요약",
                List.of(Map.of(
                        "angle_id", "angle_problem_first",
                        "title", "문제 제기 후 빠른 제품 노출형",
                        "summary", "요약",
                        "recommended", true,
                        "why_it_fits", List.of("이유"),
                        "tradeoffs", List.of("트레이드오프")
                )),
                List.of(Map.of(
                        "decision_id", "hook_style",
                        "title", "훅 방향",
                        "options", List.of(),
                        "required", true
                )),
                List.of(),
                Map.of(
                        "required_slots", List.of("hook_point", "story_direction", "core_message", "target_reaction", "cta_goal"),
                        "missing_slots", List.of("hook_point", "story_direction")
                ),
                Map.of(
                        "winning_angle", Map.of("title", "문제 제기 후 빠른 제품 노출형"),
                        "quality_scores", Map.of("overall", 0.9)
                ),
                Map.of(
                        "selection_profile", "problem_first",
                        "winning_angle", Map.of("title", "문제 제기 후 빠른 제품 노출형")
                ),
                Map.of("slot_coverage", 0.9),
                Map.of("total_latency_ms", 1400),
                List.of(new PlanningMessageResponse(
                        UUID.randomUUID(),
                        "assistant",
                        "system_summary",
                        "planning 요약",
                        null,
                        java.time.LocalDateTime.now()
                )),
                "READY_FOR_APPROVAL".equals(planningStatus),
                null,
                projectStatus,
                "PLANNING"
        );
    }
}
