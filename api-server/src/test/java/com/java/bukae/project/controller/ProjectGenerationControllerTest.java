package com.java.bukae.project.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.config.RateLimitConfig;
import com.java.bukae.config.SecurityConfig;
import com.java.bukae.project.dto.request.CreateGenerationRequest;
import com.java.bukae.project.dto.response.GenerationResponse;
import com.java.bukae.project.service.ProjectGenerationService;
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

@WebMvcTest(ProjectGenerationController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = {
        "spring.security.oauth2.client.registration.google.client-id=dummy",
        "spring.security.oauth2.client.registration.google.client-secret=dummy",
        "app.cors.allowed-origins=http://localhost:3000"
})
class ProjectGenerationControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private ProjectGenerationService projectGenerationService;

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
    @DisplayName("generation 생성 API는 request id와 preparing 상태를 반환해야 한다")
    void createGeneration_shouldReturnPreparingResponse() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID generationRequestId = UUID.randomUUID();
        UUID briefVersionId = UUID.randomUUID();
        UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com", Collections.emptyList());

        given(projectGenerationService.createGeneration(eq(projectId), eq(userId), any(CreateGenerationRequest.class)))
                .willReturn(new GenerationResponse(
                        projectId,
                        generationRequestId,
                        briefVersionId,
                        "PREPARING",
                        "single",
                        1,
                        "mvp.prompt.v1",
                        "template.route.v1",
                        null,
                        null,
                        Map.of(),
                        "",
                        Map.of(),
                        Map.of(),
                        Map.of(),
                        Map.of(),
                        Map.of(),
                        List.of(),
                        null,
                        null,
                        null,
                        "GENERATION_IN_PROGRESS",
                        "GENERATION",
                        LocalDateTime.now(),
                        null,
                        LocalDateTime.now()
                ));

        mockMvc.perform(post("/api/v1/projects/{projectId}/generations", projectId)
                        .with(Objects.requireNonNull(SecurityMockMvcRequestPostProcessors.authentication(
                                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()))))
                        .with(csrf())
                        .contentType("application/json")
                        .content(objectMapper.writeValueAsString(new CreateGenerationRequest(briefVersionId, "single", 1))))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.generationRequestId").value(generationRequestId.toString()))
                .andExpect(jsonPath("$.generationStatus").value("PREPARING"));
    }

    @Test
    @DisplayName("direct benchmark generation은 기존 project route와 Idempotency-Key를 사용해야 한다")
    void createGeneration_shouldForwardDirectBenchmarkRequestWithIdempotencyKey() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID benchmarkAnalysisId = UUID.randomUUID();
        UUID generationRequestId = UUID.randomUUID();
        UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com", Collections.emptyList());
        String idempotencyKey = "direct-benchmark-controller-1";

        given(projectGenerationService.createGeneration(
                eq(projectId), eq(userId), any(CreateGenerationRequest.class), eq(idempotencyKey)
        )).willReturn(new GenerationResponse(
                projectId,
                generationRequestId,
                UUID.randomUUID(),
                "PREPARING",
                "DIRECT_BENCHMARK_V1",
                1,
                "mvp.prompt.v1",
                "template.route.v1",
                null,
                null,
                Map.of(),
                "",
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                List.of(),
                null,
                null,
                null,
                "GENERATION_IN_PROGRESS",
                "GENERATION",
                LocalDateTime.now(),
                null,
                LocalDateTime.now()
        ));

        mockMvc.perform(post("/api/v1/projects/{projectId}/generations", projectId)
                        .with(Objects.requireNonNull(SecurityMockMvcRequestPostProcessors.authentication(
                                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()))))
                        .with(csrf())
                        .header("Idempotency-Key", idempotencyKey)
                        .contentType("application/json")
                        .content(objectMapper.writeValueAsString(CreateGenerationRequest.directBenchmark(benchmarkAnalysisId))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.generationRequestId").value(generationRequestId.toString()))
                .andExpect(jsonPath("$.generationMode").value("DIRECT_BENCHMARK_V1"));
    }

    @Test
    @DisplayName("generation 조회 API는 preview와 artifact 링크를 반환해야 한다")
    void getGeneration_shouldReturnPreviewPayload() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID generationRequestId = UUID.randomUUID();
        UUID briefVersionId = UUID.randomUUID();
        UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com", Collections.emptyList());

        given(projectGenerationService.getGeneration(projectId, generationRequestId, userId))
                .willReturn(new GenerationResponse(
                        projectId,
                        generationRequestId,
                        briefVersionId,
                        "COMPLETED",
                        "single",
                        1,
                        "mvp.prompt.v1",
                        "template.route.v1",
                        "/guide",
                        "/script",
                        Map.of(
                                "hook_strategy", "문제 제기형",
                                "scenes", List.of(
                                        Map.of(
                                                "scene_no", 1,
                                                "title", "문제 장면",
                                                "visual", "소파 위 반려동물 털 클로즈업",
                                                "duration_sec", 4
                                        ),
                                        Map.of(
                                                "scene_no", 2,
                                                "title", "해결 장면",
                                                "visual", "청소기가 털을 흡입하는 장면",
                                                "duration_sec", 5
                                        )
                                ),
                                "qa_surface", Map.of("quality_gate", Map.of("passed", true)),
                                "evaluation_trace", Map.of("prompt_contract", "aligned"),
                                "latency_trace", Map.of("total_latency_ms", 2450)
                        ),
                        "# script",
                        Map.of("quality_gate", Map.of("passed", true)),
                        Map.of("prompt_contract", "aligned"),
                        Map.of("total_latency_ms", 2450),
                        Map.of("verdict", "품질 양호"),
                        Map.of("selected_variant_id", "balanced"),
                        List.of(),
                        null,
                        null,
                        null,
                        "COMPLETED",
                        "RESULT",
                        LocalDateTime.now(),
                        LocalDateTime.now(),
                        LocalDateTime.now()
                ));

        mockMvc.perform(get("/api/v1/projects/{projectId}/generations/{generationRequestId}", projectId, generationRequestId)
                        .with(Objects.requireNonNull(SecurityMockMvcRequestPostProcessors.authentication(
                                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities())))))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.guideUrl").value("/guide"))
                .andExpect(jsonPath("$.scriptPreview").value("# script"))
                .andExpect(jsonPath("$.guidePreview.hook_strategy").value("문제 제기형"))
                .andExpect(jsonPath("$.guidePreview.scenes[0].scene_no").value(1))
                .andExpect(jsonPath("$.guidePreview.scenes[0].title").value("문제 장면"))
                .andExpect(jsonPath("$.guidePreview.scenes[0].visual").value("소파 위 반려동물 털 클로즈업"))
                .andExpect(jsonPath("$.guidePreview.scenes[0].duration_sec").value(4))
                .andExpect(jsonPath("$.guidePreview.scenes[0].sceneNo").doesNotExist())
                .andExpect(jsonPath("$.guidePreview.scenes[0].durationSec").doesNotExist())
                .andExpect(jsonPath("$.scenes").doesNotExist())
                .andExpect(jsonPath("$.qaSurface.quality_gate.passed").value(true))
                .andExpect(jsonPath("$.evaluationTrace.prompt_contract").value("aligned"))
                .andExpect(jsonPath("$.latencyTrace.total_latency_ms").value(2450))
                .andExpect(jsonPath("$.generationQualityReview.verdict").value("품질 양호"))
                .andExpect(jsonPath("$.variantBundle.selected_variant_id").value("balanced"));
    }
}
