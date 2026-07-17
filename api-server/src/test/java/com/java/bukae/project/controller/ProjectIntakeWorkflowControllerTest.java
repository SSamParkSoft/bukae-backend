package com.java.bukae.project.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.config.RateLimitConfig;
import com.java.bukae.config.SecurityConfig;
import com.java.bukae.project.dto.request.SubmitIntakeRequest;
import com.java.bukae.project.dto.response.IntakeResponse;
import com.java.bukae.project.entity.ReferenceUsageMode;
import com.java.bukae.project.entity.SelectedCreationMode;
import com.java.bukae.project.service.ProjectIntakeService;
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
import org.mockito.ArgumentCaptor;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ProjectIntakeController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = {
        "spring.security.oauth2.client.registration.google.client-id=dummy",
        "spring.security.oauth2.client.registration.google.client-secret=dummy",
        "app.cors.allowed-origins=http://localhost:3000"
})
class ProjectIntakeWorkflowControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private ProjectIntakeService projectIntakeService;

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
    @DisplayName("intake 제출 API는 fact sheet와 planning 상태를 반환해야 한다")
    void submitIntake_shouldReturnFactSheet() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID intakeSubmissionId = UUID.randomUUID();
        UUID factSheetId = UUID.randomUUID();
        UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com", Collections.emptyList());

        given(projectIntakeService.submitIntake(eq(projectId), eq(userId), any(SubmitIntakeRequest.class)))
                .willReturn(new IntakeResponse(
                        projectId,
                        intakeSubmissionId,
                        1,
                        "PRODUCT_PROMOTION",
                        "SUBMITTED",
                        Map.of("product_name", "에어슬림 무선 청소기"),
                        Map.of("required_fields_completed", true),
                        factSheetId,
                        Map.of("product_name", "에어슬림 무선 청소기", "cta_goal", "상세페이지 클릭 유도"),
                        "PLANNING_READY",
                        "PLANNING",
                        LocalDateTime.now()
                ));

        String requestJson = """
                {
                  "category": "PRODUCT_PROMOTION",
                  "payload": {
                    "faceExposurePlan": "face-cam",
                    "targetDurationSec": 15,
                    "shootPlanned": false,
                    "coreMaterial": "앱 화면 녹화와 실제 사용 장면",
                    "referenceUsageMode": "structure_transfer",
                    "referenceFocusPoint": "초반 훅 구조",
                    "selectedCreationMode": "reference_template",
                    "referenceTemplatePreparationId": "550e8400-e29b-41d4-a716-446655440000",
                    "referenceTemplatePayload": {
                      "hook_slot": "문제 제기형"
                    }
                  }
                }
                """;

        mockMvc.perform(post("/api/v1/projects/{projectId}/intake", projectId)
                        .with(Objects.requireNonNull(SecurityMockMvcRequestPostProcessors.authentication(
                                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()))))
                        .with(csrf())
                        .contentType("application/json")
                        .content(requestJson))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.intakeSubmissionId").value(intakeSubmissionId.toString()))
                .andExpect(jsonPath("$.productFactSheetId").value(factSheetId.toString()))
                .andExpect(jsonPath("$.projectStatus").value("PLANNING_READY"))
                .andExpect(jsonPath("$.productFactSheet.product_name").value("에어슬림 무선 청소기"));

        ArgumentCaptor<SubmitIntakeRequest> requestCaptor = ArgumentCaptor.forClass(SubmitIntakeRequest.class);
        verify(projectIntakeService).submitIntake(eq(projectId), eq(userId), requestCaptor.capture());
        assertThat(requestCaptor.getValue().payload().referenceUsageMode()).isEqualTo(ReferenceUsageMode.STRUCTURE_TRANSFER);
        assertThat(requestCaptor.getValue().payload().referenceFocusPoint()).isEqualTo("초반 훅 구조");
        assertThat(requestCaptor.getValue().payload().selectedCreationMode()).isEqualTo(SelectedCreationMode.REFERENCE_TEMPLATE);
        assertThat(requestCaptor.getValue().payload().referenceTemplatePreparationId())
                .isEqualTo(UUID.fromString("550e8400-e29b-41d4-a716-446655440000"));
        assertThat(requestCaptor.getValue().payload().referenceTemplatePayload()).containsEntry("hook_slot", "문제 제기형");
    }

    @Test
    @DisplayName("referenceFocusPoint는 최대 길이를 검증해야 한다")
    void submitIntake_shouldValidateReferenceFocusPointLength() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com", Collections.emptyList());
        String tooLongFocusPoint = "가".repeat(2001);

        SubmitIntakeRequest request = new SubmitIntakeRequest(
                "PRODUCT_PROMOTION",
                new SubmitIntakeRequest.IntakePayload(
                        null,
                        "face-cam",
                        null,
                        15,
                        false,
                        null,
                        "앱 화면 녹화와 실제 사용 장면",
                        ReferenceUsageMode.INSPIRATION_ONLY,
                        tooLongFocusPoint
                )
        );

        mockMvc.perform(post("/api/v1/projects/{projectId}/intake", projectId)
                        .with(Objects.requireNonNull(SecurityMockMvcRequestPostProcessors.authentication(
                                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()))))
                        .with(csrf())
                        .contentType("application/json")
                        .content(objectMapper.writeValueAsString(request)))
                .andDo(print())
                .andExpect(status().isBadRequest());

        verify(projectIntakeService, never()).submitIntake(eq(projectId), eq(userId), any(SubmitIntakeRequest.class));
    }

    @Test
    @DisplayName("referenceUsageMode 공백 문자열은 기본값이 아니라 잘못된 입력으로 거절해야 한다")
    void submitIntake_shouldRejectBlankReferenceUsageMode() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com", Collections.emptyList());

        String requestJson = """
                {
                  "category": "PRODUCT_PROMOTION",
                  "payload": {
                    "faceExposurePlan": "face-cam",
                    "targetDurationSec": 15,
                    "shootPlanned": false,
                    "coreMaterial": "앱 화면 녹화와 실제 사용 장면",
                    "referenceUsageMode": "   "
                  }
                }
                """;

        mockMvc.perform(post("/api/v1/projects/{projectId}/intake", projectId)
                        .with(Objects.requireNonNull(SecurityMockMvcRequestPostProcessors.authentication(
                                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()))))
                        .with(csrf())
                        .contentType("application/json")
                        .content(requestJson))
                .andDo(print())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("C001"));

        verify(projectIntakeService, never()).submitIntake(eq(projectId), eq(userId), any(SubmitIntakeRequest.class));
    }

    @Test
    @DisplayName("intake 조회 API는 최신 제출본을 반환해야 한다")
    void getLatestIntake_shouldReturnLatestSubmission() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID intakeSubmissionId = UUID.randomUUID();
        UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com", Collections.emptyList());

        given(projectIntakeService.getLatestIntake(projectId, userId))
                .willReturn(new IntakeResponse(
                        projectId,
                        intakeSubmissionId,
                        2,
                        "PRODUCT_PROMOTION",
                        "SUBMITTED",
                        Map.of("product_name", "에어슬림 무선 청소기"),
                        Map.of("required_fields_completed", true),
                        UUID.randomUUID(),
                        Map.of("product_name", "에어슬림 무선 청소기"),
                        "PLANNING_READY",
                        "PLANNING",
                        LocalDateTime.now()
                ));

        mockMvc.perform(get("/api/v1/projects/{projectId}/intake", projectId)
                        .with(Objects.requireNonNull(SecurityMockMvcRequestPostProcessors.authentication(
                                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities())))))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.versionNo").value(2))
                .andExpect(jsonPath("$.category").value("PRODUCT_PROMOTION"));
    }
}
