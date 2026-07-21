package com.java.bukae.project.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.config.RateLimitConfig;
import com.java.bukae.config.SecurityConfig;
import com.java.bukae.project.dto.request.SubmitBenchmarkRequest;
import com.java.bukae.project.dto.response.BenchmarkAnalysisResponse;
import com.java.bukae.project.dto.response.BenchmarkSceneTranscriptItemResponse;
import com.java.bukae.project.dto.response.BenchmarkSceneTranscriptsResponse;
import com.java.bukae.project.dto.response.BenchmarkSubmissionResponse;
import com.java.bukae.project.service.ProjectBenchmarkService;
import com.java.bukae.security.handler.OAuth2AuthenticationFailureHandler;
import com.java.bukae.security.handler.OAuth2AuthenticationSuccessHandler;
import com.java.bukae.security.jwt.JwtAccessDeniedHandler;
import com.java.bukae.security.jwt.JwtAuthenticationEntryPoint;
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

@WebMvcTest(ProjectBenchmarkController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = {
        "spring.security.oauth2.client.registration.google.client-id=dummy",
        "spring.security.oauth2.client.registration.google.client-secret=dummy",
        "app.cors.allowed-origins=http://localhost:3000"
})
class ProjectWorkflowControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private ProjectBenchmarkService projectBenchmarkService;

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
    private org.springframework.security.oauth2.client.registration.ClientRegistrationRepository clientRegistrationRepository;
    @MockitoBean
    private RateLimitConfig rateLimitConfig;
    @MockitoBean
    private com.java.bukae.security.jwt.UserAccessTokenValidator userAccessTokenValidator;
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
    @DisplayName("벤치마크 제출 API는 정규화 결과와 상태를 반환해야 한다")
    void submitBenchmark_shouldReturnSubmission() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID submissionId = UUID.randomUUID();
        UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com", Collections.emptyList());

        given(projectBenchmarkService.submitBenchmark(eq(projectId), eq(userId), any(SubmitBenchmarkRequest.class)))
                .willReturn(new BenchmarkSubmissionResponse(
                        projectId,
                        submissionId,
                        "https://www.youtube.com/shorts/abcd1234",
                        "https://www.youtube.com/shorts/abcd1234",
                        "YOUTUBE",
                        "ANALYZING",
                        "BENCHMARK_ANALYZING",
                        "BENCHMARK_ANALYSIS",
                        LocalDateTime.now()
                ));

        mockMvc.perform(post("/api/v1/projects/{projectId}/benchmark", projectId)
                        .with(Objects.requireNonNull(SecurityMockMvcRequestPostProcessors.authentication(
                                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()))))
                        .with(csrf())
                        .contentType("application/json")
                        .content(objectMapper.writeValueAsString(new SubmitBenchmarkRequest(
                                "https://www.youtube.com/shorts/abcd1234"
                        ))))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.benchmarkSubmissionId").value(submissionId.toString()))
                .andExpect(jsonPath("$.platformType").value("YOUTUBE"))
                .andExpect(jsonPath("$.projectStatus").value("BENCHMARK_ANALYZING"));
    }

    @Test
    @DisplayName("벤치마크 분석 조회 API는 pending 상태를 반환할 수 있어야 한다")
    void getBenchmarkAnalysis_shouldReturnPendingPayload() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID submissionId = UUID.randomUUID();
        UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com", Collections.emptyList());

        given(projectBenchmarkService.getBenchmarkAnalysis(projectId, userId))
                .willReturn(new BenchmarkAnalysisResponse(
                        projectId,
                        submissionId,
                        null,
                        "ANALYZING",
                        "PENDING",
                        false,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        Collections.emptyMap(),
                        Collections.emptyMap(),
                        "BENCHMARK_ANALYZING",
                        "BENCHMARK_ANALYSIS",
                        null
                ));

        mockMvc.perform(get("/api/v1/projects/{projectId}/benchmark-analysis", projectId)
                        .with(Objects.requireNonNull(SecurityMockMvcRequestPostProcessors.authentication(
                                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities())))))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.analysisStatus").value("PENDING"))
                .andExpect(jsonPath("$.analysisProgress").isMap())
                .andExpect(jsonPath("$.readyForIntake").value(false));
    }

    @Test
    @DisplayName("벤치마크 씬별 대본 조회 API는 typed transcript payload를 반환해야 한다")
    void getBenchmarkSceneTranscripts_shouldReturnSceneTranscripts() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID submissionId = UUID.randomUUID();
        UUID analysisId = UUID.randomUUID();
        UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com", Collections.emptyList());

        given(projectBenchmarkService.getBenchmarkSceneTranscripts(projectId, userId))
                .willReturn(new BenchmarkSceneTranscriptsResponse(
                        projectId,
                        submissionId,
                        analysisId,
                        "COMPLETED",
                        "COMPLETED",
                        "temporal.benchmark.v3",
                        "https://www.youtube.com/shorts/demo",
                        "https://www.youtube.com/shorts/demo",
                        "YOUTUBE",
                        "ko",
                        true,
                        null,
                        1,
                        13.0,
                        "subtitle_dominant",
                        "benchmark_script_tracks.v1",
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(new BenchmarkSceneTranscriptItemResponse(
                                1,
                                "hook",
                                "0~1초",
                                0.0,
                                1.0,
                                1.0,
                                "라면을 들어 올리는 장면",
                                "와, 진짜 한번만 이렇게 먹어보세요",
                                true,
                                "음성 흐름과 화면 자막 근거를 함께 사용해 나레이션을 추론했어요.",
                                true,
                                "AI가 부정확한 답변으로 응답했어요.",
                                "와 진짜 한번만 이렇게 먹어보세요",
                                List.of(Map.of(
                                        "start_time_sec", 0.0,
                                        "end_time_sec", 1.0,
                                        "text", "와 진짜 한번만 이렇게 먹어보세요",
                                        "scope", "scene_local",
                                        "wording_trusted", false
                                )),
                                List.of("진짜 한번만"),
                                List.of("고정자막"),
                                "와, 진짜 한번만 이렇게 먹어보세요",
                                "narration",
                                "narration",
                                "PRESENT",
                                "OBSERVED",
                                ""
                        ))
                ));

        mockMvc.perform(get("/api/v1/projects/{projectId}/benchmark-analysis/scene-transcripts", projectId)
                        .with(Objects.requireNonNull(SecurityMockMvcRequestPostProcessors.authentication(
                                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities())))))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(true))
                .andExpect(jsonPath("$.sceneCount").value(1))
                .andExpect(jsonPath("$.transcriptMode").value("subtitle_dominant"))
                .andExpect(jsonPath("$.scriptTracksVersion").value("benchmark_script_tracks.v1"))
                .andExpect(jsonPath("$.fixedOverlays").isArray())
                .andExpect(jsonPath("$.narrationSegments").isArray())
                .andExpect(jsonPath("$.screenTextEvents").isArray())
                .andExpect(jsonPath("$.scenes[0].sceneNumber").value(1))
                .andExpect(jsonPath("$.scenes[0].spokenTranscript").value("와, 진짜 한번만 이렇게 먹어보세요"))
                .andExpect(jsonPath("$.scenes[0].spokenTranscriptInference").value(true))
                .andExpect(jsonPath("$.scenes[0].spokenTranscriptInferenceReason")
                        .value("음성 흐름과 화면 자막 근거를 함께 사용해 나레이션을 추론했어요."))
                .andExpect(jsonPath("$.scenes[0].spokenTranscriptInaccurate").value(true))
                .andExpect(jsonPath("$.scenes[0].spokenTranscriptInaccurateReason")
                        .value("AI가 부정확한 답변으로 응답했어요."))
                .andExpect(jsonPath("$.scenes[0].speechRecognitionEvidence[0].start_time_sec").value(0.0))
                .andExpect(jsonPath("$.scenes[0].speechRecognitionEvidence[0].end_time_sec").value(1.0))
                .andExpect(jsonPath("$.scenes[0].speechRecognitionEvidence[0].scope").value("scene_local"))
                .andExpect(jsonPath("$.scenes[0].onScreenText[0]").value("진짜 한번만"))
                .andExpect(jsonPath("$.scenes[0].overlayText[0]").value("고정자막"))
                .andExpect(jsonPath("$.scenes[0].displayScript").value("와, 진짜 한번만 이렇게 먹어보세요"))
                .andExpect(jsonPath("$.scenes[0].displayScriptSource").value("narration"));
    }
}
