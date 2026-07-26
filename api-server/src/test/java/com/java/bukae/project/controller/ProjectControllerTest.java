package com.java.bukae.project.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.config.RateLimitConfig;
import com.java.bukae.config.SecurityConfig;
import com.java.bukae.project.dto.request.ProjectCreateRequest;
import com.java.bukae.project.dto.ProjectHistorySort;
import com.java.bukae.project.dto.response.ProjectDetailResponse;
import com.java.bukae.project.dto.response.ProjectHistoryItemResponse;
import com.java.bukae.project.dto.response.ProjectHistoryPageResponse;
import com.java.bukae.project.dto.response.ProjectTimelineEventResponse;
import com.java.bukae.project.service.ProjectHistoryService;
import com.java.bukae.project.service.ProjectService;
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

@WebMvcTest(ProjectController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = {
        "spring.security.oauth2.client.registration.google.client-id=dummy",
        "spring.security.oauth2.client.registration.google.client-secret=dummy",
        "app.cors.allowed-origins=http://localhost:3000"
})
class ProjectControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private ProjectService projectService;

    @MockitoBean
    private ProjectHistoryService projectHistoryService;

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
    @DisplayName("프로젝트 생성은 인증된 사용자에게 201과 초기 상태를 반환해야 한다")
    void createProject_shouldReturnCreated() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com", Collections.emptyList());

        ProjectCreateRequest request = new ProjectCreateRequest("신규 프로젝트", "메모");
        given(projectService.createProject(eq(userId), any(ProjectCreateRequest.class)))
                .willReturn(new ProjectDetailResponse(
                        projectId,
                        userId,
                        "CREATED",
                        "PROJECT_CREATED",
                        null,
                        "신규 프로젝트",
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
                        LocalDateTime.now(),
                        LocalDateTime.now()
                ));

        mockMvc.perform(post("/api/v1/projects")
                        .with(Objects.requireNonNull(SecurityMockMvcRequestPostProcessors.authentication(
                                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()))))
                        .with(csrf())
                        .contentType("application/json")
                        .content(objectMapper.writeValueAsString(request)))
                .andDo(print())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.projectId").value(projectId.toString()))
                .andExpect(jsonPath("$.status").value("CREATED"))
                .andExpect(jsonPath("$.currentStep").value("PROJECT_CREATED"));
    }

    @Test
    @DisplayName("프로젝트 상세 조회는 인증이 없으면 401을 반환해야 한다")
    void getProject_shouldReturn401_whenUnauthenticated() throws Exception {
        mockMvc.perform(get("/api/v1/projects/{projectId}", UUID.randomUUID()))
                .andDo(print())
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("프로젝트 타임라인 조회는 이벤트 배열을 반환해야 한다")
    void getProjectTimeline_shouldReturnEvents() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com", Collections.emptyList());

        given(projectService.getTimeline(projectId, userId))
                .willReturn(List.of(
                        new ProjectTimelineEventResponse(
                                1L,
                                "PROJECT_CREATED",
                                "프로젝트가 생성되었습니다.",
                                Collections.singletonMap("title", "신규 프로젝트"),
                                LocalDateTime.now()
                        )
                ));

        mockMvc.perform(get("/api/v1/projects/{projectId}/timeline", projectId)
                        .with(Objects.requireNonNull(SecurityMockMvcRequestPostProcessors.authentication(
                                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities())))))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].eventType").value("PROJECT_CREATED"))
                .andExpect(jsonPath("$[0].payload.title").value("신규 프로젝트"));
    }

    @Test
    @DisplayName("프로젝트 히스토리 조회는 페이지 메타데이터와 5개 단위 items를 반환해야 한다")
    void getCompletedHistory_shouldReturnPagedHistory() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID generationRequestId = UUID.randomUUID();
        UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com", Collections.emptyList());

        given(projectHistoryService.getCompletedHistory(userId, null, ProjectHistorySort.NEWEST, 2, 5))
                .willReturn(new ProjectHistoryPageResponse(
                        List.of(new ProjectHistoryItemResponse(
                                projectId,
                                "프로젝트 제목",
                                "https://example.com/video",
                                "https://storage.test/thumb.jpg",
                                "대표 문구",
                                67.4,
                                generationRequestId,
                                "COMPLETED",
                                LocalDateTime.now(),
                                LocalDateTime.now()
                        )),
                        2,
                        5,
                        17,
                        4,
                        true,
                        true
                ));

        mockMvc.perform(get("/api/v1/projects/history")
                        .param("page", "2")
                        .param("size", "5")
                        .with(Objects.requireNonNull(SecurityMockMvcRequestPostProcessors.authentication(
                                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities())))))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].projectId").value(projectId.toString()))
                .andExpect(jsonPath("$.items[0].generationRequestId").value(generationRequestId.toString()))
                .andExpect(jsonPath("$.page").value(2))
                .andExpect(jsonPath("$.size").value(5))
                .andExpect(jsonPath("$.totalElements").value(17))
                .andExpect(jsonPath("$.totalPages").value(4))
                .andExpect(jsonPath("$.hasPrevious").value(true))
                .andExpect(jsonPath("$.hasNext").value(true));
    }

    @Test
    @DisplayName("프로젝트 취소는 인증된 사용자에게 200과 취소 상태를 반환해야 한다")
    void cancelProject_shouldReturnCancelledProject() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com", Collections.emptyList());

        given(projectService.cancelProject(projectId, userId))
                .willReturn(new ProjectDetailResponse(
                        projectId,
                        userId,
                        "CANCELLED",
                        "BENCHMARK_ANALYSIS",
                        null,
                        "신규 프로젝트",
                        "fixture://default",
                        null,
                        "project-workflow-id",
                        "run-1",
                        null,
                        "PROJECT_CANCELLED",
                        "사용자가 프로젝트를 취소했습니다.",
                        null,
                        null,
                        "프로젝트가 취소되었습니다. 새 project를 시작할 수 있습니다.",
                        null,
                        LocalDateTime.now(),
                        LocalDateTime.now()
                ));

        mockMvc.perform(post("/api/v1/projects/{projectId}/cancel", projectId)
                        .with(Objects.requireNonNull(SecurityMockMvcRequestPostProcessors.authentication(
                                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()))))
                        .with(csrf()))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.projectId").value(projectId.toString()))
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.lastErrorCode").value("PROJECT_CANCELLED"));
    }
}
