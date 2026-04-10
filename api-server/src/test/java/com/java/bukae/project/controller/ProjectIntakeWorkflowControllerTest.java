package com.java.bukae.project.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.config.RateLimitConfig;
import com.java.bukae.config.SecurityConfig;
import com.java.bukae.project.dto.request.SelectCategoryRequest;
import com.java.bukae.project.dto.request.SubmitIntakeRequest;
import com.java.bukae.project.dto.response.CategorySelectionResponse;
import com.java.bukae.project.dto.response.IntakeResponse;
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

@WebMvcTest(ProjectWorkflowController.class)
@Import({ SecurityConfig.class, JwtAuthenticationFilter.class })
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
    @DisplayName("카테고리 선택 API는 intake form 단계로 전이해야 한다")
    void selectCategory_shouldReturnIntakeFormState() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com", Collections.emptyList());

        given(projectIntakeService.selectCategory(eq(projectId), eq(userId), any(SelectCategoryRequest.class)))
                .willReturn(new CategorySelectionResponse(
                        projectId,
                        "PRODUCT_PROMOTION",
                        "INTAKE_READY",
                        "INTAKE_FORM"
                ));

        mockMvc.perform(post("/api/v1/projects/{projectId}/category", projectId)
                        .with(Objects.requireNonNull(SecurityMockMvcRequestPostProcessors.authentication(
                                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()))))
                        .with(csrf())
                        .contentType("application/json")
                        .content(objectMapper.writeValueAsString(new SelectCategoryRequest("PRODUCT_PROMOTION"))))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.category").value("PRODUCT_PROMOTION"))
                .andExpect(jsonPath("$.currentStep").value("INTAKE_FORM"));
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

        SubmitIntakeRequest request = new SubmitIntakeRequest(
                "PRODUCT_PROMOTION",
                new SubmitIntakeRequest.IntakePayload(
                        "https://example.com/item/123",
                        "에어슬림 무선 청소기",
                        "가벼운 무선 청소기",
                        "무거운 청소기는 자주 꺼내 쓰기 부담스럽다",
                        List.of("가볍다", "보관이 쉽다"),
                        List.of("초경량 설계"),
                        "출시 할인 15%",
                        "20~30대 1인가구",
                        "상세페이지 클릭 유도",
                        "optional",
                        "voiceover",
                        25,
                        List.of("YOUTUBE", "INSTAGRAM"),
                        true,
                        "집",
                        List.of("가볍게 꺼내 쓴다"),
                        List.of("평생 고장 안 남")
                )
        );

        mockMvc.perform(post("/api/v1/projects/{projectId}/intake", projectId)
                        .with(Objects.requireNonNull(SecurityMockMvcRequestPostProcessors.authentication(
                                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()))))
                        .with(csrf())
                        .contentType("application/json")
                        .content(objectMapper.writeValueAsString(request)))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.intakeSubmissionId").value(intakeSubmissionId.toString()))
                .andExpect(jsonPath("$.productFactSheetId").value(factSheetId.toString()))
                .andExpect(jsonPath("$.projectStatus").value("PLANNING_READY"))
                .andExpect(jsonPath("$.productFactSheet.cta_goal").value("상세페이지 클릭 유도"));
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
