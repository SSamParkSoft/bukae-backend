package com.java.bukae.agent.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.agent.dto.request.AgentJobCreateRequest;
import com.java.bukae.agent.dto.response.AgentAcceptanceSummaryResponse;
import com.java.bukae.agent.dto.response.AgentJobResponse;
import com.java.bukae.agent.entity.JobStatus;
import com.java.bukae.agent.service.AgentAcceptanceMetricsService;
import com.java.bukae.agent.service.AgentService;
import com.java.bukae.agent.sse.AgentSseSessionRegistry;
import com.java.bukae.config.RateLimitConfig;
import com.java.bukae.config.SecurityConfig;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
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
import org.springframework.security.core.Authentication;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.BDDMockito.willDoNothing;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AgentController.class)
@Import({ SecurityConfig.class, JwtAuthenticationFilter.class })
@TestPropertySource(properties = {
        "spring.security.oauth2.client.registration.google.client-id=dummy",
        "spring.security.oauth2.client.registration.google.client-secret=dummy",
        "app.cors.allowed-origins=http://localhost:3000"
})
class AgentControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private AgentService agentService;

    @MockitoBean
    private AgentAcceptanceMetricsService agentAcceptanceMetricsService;

    @MockitoBean
    private AgentSseSessionRegistry sseSessionRegistry;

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
    @DisplayName("agent job 생성은 인증 없이 호출하면 401을 반환해야 한다")
    void createAgentJob_shouldReturn401_whenUnauthenticated() throws Exception {
        AgentJobCreateRequest request = new AgentJobCreateRequest(
                "https://www.youtube.com/shorts/example",
                null,
                "상품 핵심 소구점",
                null);

        mockMvc.perform(post("/api/v1/agent/jobs")
                        .with(csrf())
                        .contentType("application/json")
                        .content(objectMapper.writeValueAsString(request)))
                .andDo(print())
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("agent job 생성은 Bearer JWT가 있으면 정상 동작해야 한다")
    void createAgentJob_shouldReturn200_whenBearerTokenProvided() throws Exception {
        UUID userId = UUID.randomUUID();
        String token = "valid-access-token";
        Authentication authentication = createAuthentication(userId);
        AgentJobCreateRequest request = new AgentJobCreateRequest(
                "https://www.youtube.com/shorts/example",
                null,
                "상품 핵심 소구점",
                null);

        givenValidToken(token, authentication);
        given(agentService.createAgentJob(eq(userId), any(AgentJobCreateRequest.class)))
                .willReturn(AgentJobResponse.builder()
                        .jobId(UUID.randomUUID())
                        .status(JobStatus.PENDING)
                        .createdAt(LocalDateTime.now())
                        .build());

        mockMvc.perform(post("/api/v1/agent/jobs")
                        .with(csrf())
                        .header("Authorization", "Bearer " + token)
                        .contentType("application/json")
                        .content(objectMapper.writeValueAsString(request)))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.jobId").exists())
                .andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    @DisplayName("agent SSE 구독은 query token 으로 인증되어야 한다")
    void subscribeEvents_shouldReturn200_whenQueryTokenProvided() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID jobId = UUID.randomUUID();
        String token = "valid-sse-token";
        Authentication authentication = createAuthentication(userId);

        givenValidToken(token, authentication);
        given(sseSessionRegistry.connect(jobId)).willReturn(new SseEmitter());

        mockMvc.perform(get("/api/v1/agent/jobs/{jobId}/events", jobId)
                        .param("token", token))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(request().asyncStarted());
    }

    @Test
    @DisplayName("agent SSE 구독은 token 이 없으면 401을 반환해야 한다")
    void subscribeEvents_shouldReturn401_whenTokenMissing() throws Exception {
        UUID jobId = UUID.randomUUID();

        mockMvc.perform(get("/api/v1/agent/jobs/{jobId}/events", jobId))
                .andDo(print())
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("agent SSE 구독은 타인 Job 이면 403을 반환해야 한다")
    void subscribeEvents_shouldReturn403_whenJobOwnedByAnotherUser() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID jobId = UUID.randomUUID();
        String token = "valid-sse-token";
        Authentication authentication = createAuthentication(userId);

        givenValidToken(token, authentication);
        willAnswer(invocation -> {
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }).given(agentService).validateJobOwnership(jobId, userId);

        mockMvc.perform(get("/api/v1/agent/jobs/{jobId}/events", jobId)
                        .param("token", token))
                .andDo(print())
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("agent job 조회는 타인 Job 이면 403을 반환해야 한다")
    void getAgentJob_shouldReturn403_whenJobOwnedByAnotherUser() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID jobId = UUID.randomUUID();
        String token = "valid-access-token";
        Authentication authentication = createAuthentication(userId);

        givenValidToken(token, authentication);
        given(agentService.getAgentJob(jobId, userId))
                .willThrow(new BusinessException(ErrorCode.ACCESS_DENIED));

        mockMvc.perform(get("/api/v1/agent/jobs/{jobId}", jobId)
                        .header("Authorization", "Bearer " + token))
                .andDo(print())
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("agent job 조회는 run summary와 latest review를 함께 반환해야 한다")
    void getAgentJob_shouldIncludeRuntimeSummary() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID jobId = UUID.randomUUID();
        String token = "valid-access-token";
        Authentication authentication = createAuthentication(userId);

        givenValidToken(token, authentication);
        given(agentService.getAgentJob(jobId, userId))
                .willReturn(AgentJobResponse.builder()
                        .jobId(jobId)
                        .status(JobStatus.ANALYZING)
                        .createdAt(LocalDateTime.now())
                        .benchmarkBreakdownUrl("https://cdn.example.com/skeleton.json")
                        .runSummary(java.util.Map.of("run_id", "run-123"))
                        .latestReview(java.util.Map.of("review_type", "output"))
                        .factGraphSummary(java.util.Map.of("product", java.util.Map.of("product_name", "CleanBot")))
                        .build());

        mockMvc.perform(get("/api/v1/agent/jobs/{jobId}", jobId)
                        .header("Authorization", "Bearer " + token))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.runSummary.run_id").value("run-123"))
                .andExpect(jsonPath("$.latestReview.review_type").value("output"))
                .andExpect(jsonPath("$.benchmarkBreakdownUrl").value("https://cdn.example.com/skeleton.json"));
    }

    @Test
    @DisplayName("acceptance summary 조회는 인증된 사용자에게 운영 지표를 반환해야 한다")
    void getAcceptanceSummary_shouldReturnMetrics() throws Exception {
        UUID userId = UUID.randomUUID();
        String token = "valid-access-token";
        Authentication authentication = createAuthentication(userId);

        givenValidToken(token, authentication);
        given(agentAcceptanceMetricsService.getCurrentSummary()).willReturn(
                AgentAcceptanceSummaryResponse.builder()
                        .totalRuns(10)
                        .terminalRuns(10)
                        .terminalConvergenceRate(100.0)
                        .repeatQuestionRate(2.5)
                        .medianTurns(4.0)
                        .criticalClaimSafetyFailCount(0)
                        .checks(Map.of("terminal_convergence", Map.of("passed", true)))
                        .build()
        );

        mockMvc.perform(get("/api/v1/agent/jobs/metrics/acceptance")
                        .header("Authorization", "Bearer " + token))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRuns").value(10))
                .andExpect(jsonPath("$.terminalConvergenceRate").value(100.0))
                .andExpect(jsonPath("$.checks.terminal_convergence.passed").value(true));
    }

    @Test
    @DisplayName("agent 답변 제출은 타인 Job 이면 403을 반환해야 한다")
    void submitAnswer_shouldReturn403_whenJobOwnedByAnotherUser() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID jobId = UUID.randomUUID();
        String token = "valid-access-token";
        Authentication authentication = createAuthentication(userId);

        givenValidToken(token, authentication);
        willAnswer(invocation -> {
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }).given(agentService).submitInterviewAnswer(eq(jobId), eq(userId), any());

        mockMvc.perform(post("/api/v1/agent/jobs/{jobId}/answers", jobId)
                        .with(csrf())
                        .header("Authorization", "Bearer " + token)
                        .contentType("application/json")
                        .content("""
                                {"answer":"테스트 답변"}
                                """))
                .andDo(print())
                .andExpect(status().isForbidden());
    }

    private void givenValidToken(String token, Authentication authentication) {
        willDoNothing().given(jwtTokenProvider).validateToken(token);
        given(jwtTokenProvider.getAuthentication(token)).willReturn(authentication);
    }

    private Authentication createAuthentication(UUID userId) {
        UserPrincipal principal = UserPrincipal.createFromToken(userId, "agent@test.com", Collections.emptyList());
        return new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
    }
}
