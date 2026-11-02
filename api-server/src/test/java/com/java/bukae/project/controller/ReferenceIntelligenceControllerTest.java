package com.java.bukae.project.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.config.RateLimitConfig;
import com.java.bukae.config.SecurityConfig;
import com.java.bukae.project.dto.response.ReferenceAnalysisHistoryItemResponse;
import com.java.bukae.project.dto.response.ReferenceAnalysisHistoryPageResponse;
import com.java.bukae.project.dto.request.ReferenceArtifactUseRequest;
import com.java.bukae.project.dto.response.ReferenceAnalysisResponse;
import com.java.bukae.project.dto.response.ReferenceArtifactUseResponse;
import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import com.java.bukae.project.dto.ProjectHistoryPlatform;
import com.java.bukae.project.service.ReferenceIntelligenceService;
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
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ReferenceIntelligenceController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = {
        "spring.security.oauth2.client.registration.google.client-id=dummy",
        "spring.security.oauth2.client.registration.google.client-secret=dummy",
        "app.cors.allowed-origins=http://localhost:3000"
})
class ReferenceIntelligenceControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private ReferenceIntelligenceService referenceIntelligenceService;

    @MockitoBean
    private com.java.bukae.project.service.ReferencePlanningGuideService planningGuideService;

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

    @MockitoBean
    private com.java.bukae.project.admission.PublicAdmissionCoordinator admissionCoordinator;

    @BeforeEach
    void setUp() throws Exception {
        given(admissionCoordinator.admit(any(), any(), any(), any(), any())).willAnswer(invocation ->
                ((java.util.function.Supplier<?>) invocation.getArgument(4)).get());
        Bucket bucket = Mockito.mock(Bucket.class);
        given(bucket.tryConsume(1)).willReturn(true);
        given(rateLimitConfig.resolveBucket()).willReturn(bucket);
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
    void planningGuideUsesAuthenticatedOwnerWithoutRecordingArtifact() throws Exception {
        UUID owner = UUID.randomUUID(), id = UUID.randomUUID();
        var principal = UserPrincipal.createFromToken(owner, "user@test.com", Collections.emptyList());
        given(planningGuideService.getGuide(owner, id)).willReturn(
                new com.java.bukae.project.dto.response.ReferencePlanningGuideResponse(
                        "reference-analysis-planning-guide.v1", "공통 지침\n"));
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                        "/api/v1/reference-analyses/{id}/planning-guide", id)
                        .with(authentication(new UsernamePasswordAuthenticationToken(
                                principal, null, principal.getAuthorities()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value("reference-analysis-planning-guide.v1"))
                .andExpect(jsonPath("$.instructions").value("공통 지침\n"));
        Mockito.verify(planningGuideService).getGuide(owner, id);
        Mockito.verifyNoInteractions(referenceIntelligenceService);
    }

    @Test
    void planningGuidePreservesOwnerStateAndPlanErrors() throws Exception {
        UUID owner = UUID.randomUUID(), id = UUID.randomUUID();
        var principal = UserPrincipal.createFromToken(owner, "user@test.com", Collections.emptyList());
        for (var code : List.of(com.java.bukae.exception.ErrorCode.NOT_FOUND,
                com.java.bukae.exception.ErrorCode.INVALID_INPUT_VALUE,
                com.java.bukae.exception.ErrorCode.REFERENCE_ANALYSIS_VERSION_UNSUPPORTED,
                com.java.bukae.exception.ErrorCode.PRO_SUBSCRIPTION_REQUIRED)) {
            Mockito.doThrow(new com.java.bukae.exception.BusinessException(code))
                    .when(planningGuideService).getGuide(owner, id);
            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                            "/api/v1/reference-analyses/{id}/planning-guide", id)
                            .with(authentication(new UsernamePasswordAuthenticationToken(
                                    principal, null, principal.getAuthorities()))))
                    .andExpect(status().is(code.getStatus().value()))
                    .andExpect(jsonPath("$.code").value(code.getCode()));
        }
        Mockito.verifyNoInteractions(referenceIntelligenceService);
    }

    @Test
    void createIndividual_returnsDurablePayloadConflictAs409() throws Exception {
        UUID owner = UUID.randomUUID();
        UserPrincipal principal = UserPrincipal.createFromToken(owner, "user@test.com", Collections.emptyList());
        given(referenceIntelligenceService.createIndividual(eq(owner), any(), eq("reused")))
                .willThrow(new com.java.bukae.exception.BusinessException(
                        com.java.bukae.exception.ErrorCode.REFERENCE_ANALYSIS_IDEMPOTENCY_KEY_REUSED));
        mockMvc.perform(post("/api/v1/reference-analyses")
                        .with(authentication(new UsernamePasswordAuthenticationToken(
                                principal, null, principal.getAuthorities())))
                        .with(csrf()).header("Idempotency-Key", "reused")
                        .contentType("application/json")
                        .content("{\"sourceUrl\":\"https://youtu.be/different\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REFERENCE_ANALYSIS_IDEMPOTENCY_KEY_REUSED"));
    }

    @Test
    void createIndividual_acceptsTenAdditionalRequestsWhileResponsesRemainQueued() throws Exception {
        UUID owner = UUID.randomUUID();
        UserPrincipal principal = UserPrincipal.createFromToken(owner, "user@test.com", Collections.emptyList());
        given(referenceIntelligenceService.createIndividual(eq(owner), any(), any())).willAnswer(invocation -> {
            com.java.bukae.project.dto.request.CreateReferenceAnalysisRequest request = invocation.getArgument(1);
            return new ReferenceAnalysisResponse(ReferenceAnalysisResponse.SCHEMA_VERSION,
                    UUID.randomUUID(), UUID.randomUUID(), request.sourceUrl(), "YOUTUBE", "queued", null,
                    null, null, ReferenceAnalysisStatus.QUEUED, null, null, LocalDateTime.now(), LocalDateTime.now());
        });
        for (int index = 0; index < 10; index++) {
            mockMvc.perform(post("/api/v1/reference-analyses")
                            .with(authentication(new UsernamePasswordAuthenticationToken(
                                    principal, null, principal.getAuthorities())))
                            .with(csrf()).header("Idempotency-Key", "queued-" + index)
                            .contentType("application/json")
                            .content("{\"sourceUrl\":\"https://youtu.be/queued-" + index + "\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("QUEUED"));
        }
        Mockito.verify(referenceIntelligenceService, Mockito.times(10)).createIndividual(eq(owner), any(), any());
    }

    @Test
    void shootingGuideRoute_isRemoved() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID referenceAnalysisId = UUID.randomUUID();
        UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com", Collections.emptyList());

        mockMvc.perform(post("/api/v1/reference-analyses/{id}/guide-generations", referenceAnalysisId)
                        .with(Objects.requireNonNull(authentication(
                                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()))))
                        .with(csrf())
                        .contentType("application/json")
                        .content("{\"outputProfile\":\"SHOOTING_GUIDE_SCRIPT_V1\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void createIndividual_acceptsSourceUrlOnlyRequest() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID referenceAnalysisId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com", Collections.emptyList());
        given(referenceIntelligenceService.createIndividual(any(), any(), eq("source-only-controller")))
                .willReturn(new ReferenceAnalysisResponse(
                        ReferenceAnalysisResponse.SCHEMA_VERSION,
                        referenceAnalysisId,
                        sourceId,
                        "https://youtu.be/source-only",
                        "YOUTUBE",
                        "source-only",
                        null,
                        null,
                        null,
                        ReferenceAnalysisStatus.QUEUED,
                        null,
                        null,
                        LocalDateTime.now(),
                        LocalDateTime.now()));

        mockMvc.perform(post("/api/v1/reference-analyses")
                        .with(Objects.requireNonNull(authentication(
                                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()))))
                        .with(csrf())
                        .header("Idempotency-Key", "source-only-controller")
                        .contentType("application/json")
                        .content("{\"sourceUrl\":\"https://youtu.be/source-only\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void createIndividual_serializesTopLevelCanonicalDuration() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID referenceAnalysisId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com", Collections.emptyList());
        given(referenceIntelligenceService.createIndividual(any(), any(), eq("duration-controller")))
                .willReturn(new ReferenceAnalysisResponse(
                        ReferenceAnalysisResponse.SCHEMA_VERSION, referenceAnalysisId, sourceId,
                        "https://youtu.be/duration", "YOUTUBE", "duration", new BigDecimal("84.123"),
                        "title", null, ReferenceAnalysisStatus.QUEUED, null, null,
                        LocalDateTime.now(), LocalDateTime.now()));

        mockMvc.perform(post("/api/v1/reference-analyses")
                        .with(Objects.requireNonNull(authentication(
                                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()))))
                        .with(csrf())
                        .header("Idempotency-Key", "duration-controller")
                        .contentType("application/json")
                        .content("{\"sourceUrl\":\"https://youtu.be/duration\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.durationSec").value(84.123));
    }

    @Test
    void history_returnsCompletedV3AndMarkedNonterminalRowsFromFilteredPage() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID completedId = UUID.randomUUID();
        UUID queuedId = UUID.randomUUID();
        UUID completedSourceId = UUID.randomUUID();
        UUID queuedSourceId = UUID.randomUUID();
        UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com", Collections.emptyList());
        LocalDateTime now = LocalDateTime.now();
        given(referenceIntelligenceService.history(userId, 0, 20, null, "CREATED_AT_DESC", null, null))
                .willReturn(new ReferenceAnalysisHistoryPageResponse(
                        List.of(
                                new ReferenceAnalysisHistoryItemResponse(
                                        completedId, completedSourceId, "completed", "YOUTUBE", "completed",
                                        ReferenceAnalysisStatus.COMPLETED, now, now, List.of()),
                                new ReferenceAnalysisHistoryItemResponse(
                                        queuedId, queuedSourceId, "queued", "YOUTUBE", "queued",
                                        ReferenceAnalysisStatus.QUEUED, now, now, List.of())
                        ),
                        0, 20, 2, 1, false, false));

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                        "/api/v1/reference-analyses")
                        .param("page", "0")
                        .param("size", "20")
                        .param("sort", "CREATED_AT_DESC")
                        .with(Objects.requireNonNull(authentication(
                                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities())))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].referenceAnalysisId").value(completedId.toString()))
                .andExpect(jsonPath("$.items[0].status").value("COMPLETED"))
                .andExpect(jsonPath("$.items[1].referenceAnalysisId").value(queuedId.toString()))
                .andExpect(jsonPath("$.items[1].status").value("QUEUED"))
                .andExpect(jsonPath("$.totalElements").value(2));
    }

    @Test
    void history_combinesOptionalPlatformWithExistingFilters() throws Exception {
        UUID userId = UUID.randomUUID(), categoryId = UUID.randomUUID();
        UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com", Collections.emptyList());
        for (var platform : ProjectHistoryPlatform.values()) {
            given(referenceIntelligenceService.history(userId, 1, 2, ReferenceAnalysisStatus.COMPLETED,
                    "CREATED_AT_ASC", categoryId, platform))
                    .willReturn(new ReferenceAnalysisHistoryPageResponse(List.of(), 1, 2, 5, 3, true, true));
            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/reference-analyses")
                            .param("platform", platform.name()).param("status", "COMPLETED")
                            .param("categoryId", categoryId.toString()).param("sort", "CREATED_AT_ASC")
                            .param("page", "1").param("size", "2")
                            .with(Objects.requireNonNull(authentication(new UsernamePasswordAuthenticationToken(
                                    principal, null, principal.getAuthorities())))))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(5));
            Mockito.verify(referenceIntelligenceService).history(userId, 1, 2, ReferenceAnalysisStatus.COMPLETED,
                    "CREATED_AT_ASC", categoryId, platform);
        }
        for (String invalid : List.of("BOGUS", "youtube")) {
            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/reference-analyses")
                            .param("platform", invalid)
                            .with(Objects.requireNonNull(authentication(new UsernamePasswordAuthenticationToken(
                                    principal, null, principal.getAuthorities())))))
                    .andExpect(status().isBadRequest());
        }
    }

    @Test
    void useArtifact_returnsClosedEntitlementResponse() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID referenceAnalysisId = UUID.randomUUID();
        UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com", Collections.emptyList());
        given(referenceIntelligenceService.useArtifact(any(), eq(referenceAnalysisId), any(), eq("artifact-controller-1")))
                .willReturn(new ReferenceArtifactUseResponse(
                        referenceAnalysisId,
                        ReferenceArtifactUseRequest.ArtifactType.PROMPT,
                        true));

        mockMvc.perform(post("/api/v1/reference-analyses/{id}/artifacts/use", referenceAnalysisId)
                        .with(Objects.requireNonNull(authentication(
                                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()))))
                        .with(csrf())
                        .header("Idempotency-Key", "artifact-controller-1")
                        .contentType("application/json")
                        .content(objectMapper.writeValueAsString(
                                new ReferenceArtifactUseRequest(ReferenceArtifactUseRequest.ArtifactType.PROMPT))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.referenceAnalysisId").value(referenceAnalysisId.toString()))
                .andExpect(jsonPath("$.artifactType").value("PROMPT"))
                .andExpect(jsonPath("$.allowed").value(true));
    }
}
