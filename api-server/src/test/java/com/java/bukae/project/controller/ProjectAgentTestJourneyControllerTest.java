package com.java.bukae.project.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.config.RateLimitConfig;
import com.java.bukae.config.SecurityConfig;
import com.java.bukae.project.dto.request.CreateGenerationRequest;
import com.java.bukae.project.dto.request.ProjectCreateRequest;
import com.java.bukae.project.dto.request.RequestBriefRevisionRequest;
import com.java.bukae.project.dto.request.SelectCategoryRequest;
import com.java.bukae.project.dto.request.SubmitBenchmarkRequest;
import com.java.bukae.project.dto.request.SubmitPlanningMessageRequest;
import com.java.bukae.project.dto.request.SubmitReferenceSelectionRequest;
import com.java.bukae.project.dto.request.SubmitIntakeRequest;
import com.java.bukae.project.dto.response.BenchmarkAnalysisResponse;
import com.java.bukae.project.dto.response.BenchmarkSubmissionResponse;
import com.java.bukae.project.dto.response.BriefDetailResponse;
import com.java.bukae.project.dto.response.BriefSummaryResponse;
import com.java.bukae.project.dto.response.CategorySelectionResponse;
import com.java.bukae.project.dto.response.FailureSurfaceResponse;
import com.java.bukae.project.dto.response.GenerationResponse;
import com.java.bukae.project.dto.response.IntakeResponse;
import com.java.bukae.project.dto.response.PlanningMessageResponse;
import com.java.bukae.project.dto.response.PlanningResponse;
import com.java.bukae.project.dto.response.ProjectDetailResponse;
import com.java.bukae.project.dto.response.ReferenceSelectionResponse;
import com.java.bukae.project.service.ProjectBenchmarkService;
import com.java.bukae.project.service.ProjectBriefService;
import com.java.bukae.project.service.ProjectGenerationService;
import com.java.bukae.project.service.ProjectIntakeService;
import com.java.bukae.project.service.ProjectPlanningService;
import com.java.bukae.project.service.ProjectService;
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
import org.springframework.test.web.servlet.request.RequestPostProcessor;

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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({
        ProjectController.class,
        ProjectWorkflowController.class,
        ProjectBriefController.class,
        ProjectGenerationController.class
})
@Import({ SecurityConfig.class, JwtAuthenticationFilter.class })
@TestPropertySource(properties = {
        "spring.security.oauth2.client.registration.google.client-id=dummy",
        "spring.security.oauth2.client.registration.google.client-secret=dummy",
        "app.cors.allowed-origins=http://localhost:3000"
})
class ProjectAgentTestJourneyControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private ProjectService projectService;

    @MockitoBean
    private ProjectBenchmarkService projectBenchmarkService;

    @MockitoBean
    private ProjectIntakeService projectIntakeService;

    @MockitoBean
    private ProjectPlanningService projectPlanningService;

    @MockitoBean
    private ProjectBriefService projectBriefService;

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
    @DisplayName("agent-test happy path API 여정은 benchmark부터 generation preview까지 끊기지 않아야 한다")
    void agentTestHappyPathJourney_shouldStayConnectedAcrossApiSequence() throws Exception {
        JourneyFixture fixture = JourneyFixture.create();
        UserPrincipal principal = fixture.principal();

        given(projectService.createProject(eq(fixture.userId), any(ProjectCreateRequest.class)))
                .willReturn(fixture.createdProjectResponse());
        given(projectBenchmarkService.submitBenchmark(eq(fixture.projectId), eq(fixture.userId), any(SubmitBenchmarkRequest.class)))
                .willReturn(fixture.benchmarkSubmissionResponse());
        given(projectBenchmarkService.getBenchmarkAnalysis(fixture.projectId, fixture.userId))
                .willReturn(fixture.benchmarkAnalysisResponse());
        given(projectBenchmarkService.submitReferenceSelection(eq(fixture.projectId), eq(fixture.userId), any(SubmitReferenceSelectionRequest.class)))
                .willReturn(fixture.referenceSelectionResponse());
        given(projectIntakeService.selectCategory(eq(fixture.projectId), eq(fixture.userId), any(SelectCategoryRequest.class)))
                .willReturn(fixture.categorySelectionResponse());
        given(projectIntakeService.submitIntake(eq(fixture.projectId), eq(fixture.userId), any(SubmitIntakeRequest.class)))
                .willReturn(fixture.intakeResponse());
        given(projectPlanningService.getPlanning(fixture.projectId, fixture.userId))
                .willReturn(fixture.waitingPlanningResponse());
        given(projectPlanningService.submitPlanningMessage(eq(fixture.projectId), eq(fixture.userId), any(SubmitPlanningMessageRequest.class)))
                .willReturn(fixture.readyPlanningResponse());
        given(projectBriefService.getBriefs(fixture.projectId, fixture.userId))
                .willReturn(List.of(fixture.briefSummaryResponse()));
        given(projectBriefService.getBrief(fixture.projectId, fixture.briefVersionId, fixture.userId))
                .willReturn(fixture.briefReadyResponse());
        given(projectBriefService.approveBrief(fixture.projectId, fixture.briefVersionId, fixture.userId))
                .willReturn(fixture.briefApprovedResponse());
        given(projectGenerationService.createGeneration(eq(fixture.projectId), eq(fixture.userId), any(CreateGenerationRequest.class)))
                .willReturn(fixture.generationPreparingResponse());
        given(projectGenerationService.getGeneration(fixture.projectId, fixture.generationRequestId, fixture.userId))
                .willReturn(fixture.generationCompletedResponse());

        mockMvc.perform(post("/api/v1/projects")
                        .with(authentication(principal))
                        .with(csrf())
                        .contentType("application/json")
                        .content(objectMapper.writeValueAsString(new ProjectCreateRequest("Agent Test", "journey", "qa-agent"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.projectId").value(fixture.projectId.toString()))
                .andExpect(jsonPath("$.currentStep").value("PROJECT_CREATED"));

        mockMvc.perform(post("/api/v1/projects/{projectId}/benchmark", fixture.projectId)
                        .with(authentication(principal))
                        .with(csrf())
                        .contentType("application/json")
                        .content(objectMapper.writeValueAsString(
                                new SubmitBenchmarkRequest("https://www.youtube.com/shorts/demo123", List.of("hook", "subtitle_style"))
                        )))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.benchmarkSubmissionId").value(fixture.benchmarkSubmissionId.toString()))
                .andExpect(jsonPath("$.projectStatus").value("BENCHMARK_ANALYSIS_IN_PROGRESS"));

        mockMvc.perform(get("/api/v1/projects/{projectId}/benchmark-analysis", fixture.projectId)
                        .with(authentication(principal)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.readyForReferenceSelection").value(true))
                .andExpect(jsonPath("$.hookSummary").value("첫 1초 안에 청소기 무게 차이를 보여준다"))
                .andExpect(jsonPath("$.adaptableElements[0]").value("문제 제기 직후 비교 컷"));

        mockMvc.perform(post("/api/v1/projects/{projectId}/reference-selection", fixture.projectId)
                        .with(authentication(principal))
                        .with(csrf())
                        .contentType("application/json")
                        .content(objectMapper.writeValueAsString(
                                new SubmitReferenceSelectionRequest(List.of("structure", "subtitle_style"), "구조와 자막 리듬은 참고")
                        )))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.referenceSelectionId").value(fixture.referenceSelectionId.toString()))
                .andExpect(jsonPath("$.currentStep").value("INTAKE_FORM"));

        mockMvc.perform(post("/api/v1/projects/{projectId}/category", fixture.projectId)
                        .with(authentication(principal))
                        .with(csrf())
                        .contentType("application/json")
                        .content(objectMapper.writeValueAsString(new SelectCategoryRequest("PRODUCT_PROMOTION"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.category").value("PRODUCT_PROMOTION"))
                .andExpect(jsonPath("$.currentStep").value("INTAKE_FORM"));

        mockMvc.perform(post("/api/v1/projects/{projectId}/intake", fixture.projectId)
                        .with(authentication(principal))
                        .with(csrf())
                        .contentType("application/json")
                        .content(objectMapper.writeValueAsString(fixture.submitIntakeRequest())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.productFactSheet.product_name").value("에어슬림 무선 청소기"))
                .andExpect(jsonPath("$.projectStatus").value("PLANNING_READY"))
                .andExpect(jsonPath("$.currentStep").value("PLANNING"));

        mockMvc.perform(get("/api/v1/projects/{projectId}/planning", fixture.projectId)
                        .with(authentication(principal)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.planningStatus").value("WAITING_FOR_USER"))
                .andExpect(jsonPath("$.candidateAngles[0].angle_id").value("angle_problem_first"))
                .andExpect(jsonPath("$.canonicalSlotState.missing_slots[0]").value("hook_point"))
                .andExpect(jsonPath("$.planningSurface.selection_profile").value("problem_first"))
                .andExpect(jsonPath("$.latencyTrace.total_latency_ms").value(1500));

        mockMvc.perform(post("/api/v1/projects/{projectId}/planning/messages", fixture.projectId)
                        .with(authentication(principal))
                        .with(csrf())
                        .contentType("application/json")
                        .content(objectMapper.writeValueAsString(new SubmitPlanningMessageRequest("이 방향으로 진행해줘", "free_text"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.planningStatus").value("READY_FOR_APPROVAL"))
                .andExpect(jsonPath("$.readyForApproval").value(true))
                .andExpect(jsonPath("$.projectStatus").value("BRIEF_REVIEW_READY"));

        mockMvc.perform(get("/api/v1/projects/{projectId}/briefs", fixture.projectId)
                        .with(authentication(principal)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].briefVersionId").value(fixture.briefVersionId.toString()))
                .andExpect(jsonPath("$[0].status").value("REVIEW_READY"));

        mockMvc.perform(get("/api/v1/projects/{projectId}/briefs/{briefVersionId}", fixture.projectId, fixture.briefVersionId)
                        .with(authentication(principal)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.projectBrief.hook_direction").value("문제 제기 후 즉시 제품 전환"))
                .andExpect(jsonPath("$.projectStatus").value("BRIEF_REVIEW_READY"));

        mockMvc.perform(post("/api/v1/projects/{projectId}/briefs/{briefVersionId}/approve", fixture.projectId, fixture.briefVersionId)
                        .with(authentication(principal))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"))
                .andExpect(jsonPath("$.currentStep").value("GENERATION"));

        mockMvc.perform(post("/api/v1/projects/{projectId}/generations", fixture.projectId)
                        .with(authentication(principal))
                        .with(csrf())
                        .contentType("application/json")
                        .content(objectMapper.writeValueAsString(new CreateGenerationRequest(fixture.briefVersionId, "single", 1))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.generationRequestId").value(fixture.generationRequestId.toString()))
                .andExpect(jsonPath("$.generationStatus").value("PREPARING"));

        mockMvc.perform(get("/api/v1/projects/{projectId}/generations/{generationRequestId}", fixture.projectId, fixture.generationRequestId)
                        .with(authentication(principal)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.guidePreview.generation_quality_review.verdict").value("품질 양호"))
                .andExpect(jsonPath("$.qaSurface.quality_gate.passed").value(true))
                .andExpect(jsonPath("$.latencyTrace.total_latency_ms").value(2700))
                .andExpect(jsonPath("$.generationQualityReview.verdict").value("품질 양호"))
                .andExpect(jsonPath("$.variantBundle.selected_variant_id").value("balanced"))
                .andExpect(jsonPath("$.currentStep").value("RESULT"));
    }

    @Test
    @DisplayName("agent-test revise loop API 여정은 generation 포커스와 brief revise를 planning으로 다시 연결해야 한다")
    void agentTestRevisionJourney_shouldExposeRevisionFocusAndReturnToPlanning() throws Exception {
        JourneyFixture fixture = JourneyFixture.create();
        UserPrincipal principal = fixture.principal();

        given(projectPlanningService.getPlanning(fixture.projectId, fixture.userId))
                .willReturn(fixture.revisionPlanningResponse());
        given(projectGenerationService.getGeneration(fixture.projectId, fixture.generationRequestId, fixture.userId))
                .willReturn(fixture.generationRevisionFocusedResponse());
        given(projectBriefService.requestRevision(eq(fixture.projectId), eq(fixture.briefVersionId), eq(fixture.userId), any(RequestBriefRevisionRequest.class)))
                .willReturn(fixture.briefRevisionRequestedResponse());

        mockMvc.perform(get("/api/v1/projects/{projectId}/planning", fixture.projectId)
                        .with(authentication(principal)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canonicalSlotState.reopened_slots[0]").value("cta_goal"))
                .andExpect(jsonPath("$.canonicalSlotState.requested_values.cta_goal").value("상세페이지 클릭을 더 직접적으로 유도"))
                .andExpect(jsonPath("$.planningSurface.selection_profile").value("problem_first"));

        mockMvc.perform(get("/api/v1/projects/{projectId}/generations/{generationRequestId}", fixture.projectId, fixture.generationRequestId)
                        .with(authentication(principal)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.guidePreview.production_surface.revision_focus.reopened_slots[0]").value("cta_goal"))
                .andExpect(jsonPath("$.qaSurface.revision_focus.reopened_slots[0]").value("cta_goal"))
                .andExpect(jsonPath("$.guidePreview.generation_strategy_context.revision_hints.requested_values.cta_goal")
                        .value("상세페이지 클릭을 더 직접적으로 유도"));

        mockMvc.perform(post("/api/v1/projects/{projectId}/briefs/{briefVersionId}/revise", fixture.projectId, fixture.briefVersionId)
                        .with(authentication(principal))
                        .with(csrf())
                        .contentType("application/json")
                        .content(objectMapper.writeValueAsString(new RequestBriefRevisionRequest("CTA를 더 직접적으로 바꿔줘"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.projectStatus").value("PLANNING_IN_PROGRESS"))
                .andExpect(jsonPath("$.currentStep").value("PLANNING"))
                .andExpect(jsonPath("$.projectBrief.hook_direction").value("문제 제기 후 즉시 제품 전환"));
    }

    @Test
    @DisplayName("agent-test failure surface는 hub와 generation 화면이 바로 쓸 수 있는 힌트를 반환해야 한다")
    void agentTestFailureSurfaceJourney_shouldExposeHubAndGenerationHints() throws Exception {
        JourneyFixture fixture = JourneyFixture.create();
        UserPrincipal principal = fixture.principal();

        given(projectService.getProject(fixture.projectId, fixture.userId))
                .willReturn(fixture.projectFailureResponse());
        given(projectGenerationService.getGeneration(fixture.projectId, fixture.generationRequestId, fixture.userId))
                .willReturn(fixture.generationFailedResponse());

        mockMvc.perform(get("/api/v1/projects/{projectId}", fixture.projectId)
                        .with(authentication(principal)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.failure.stage").value("PLANNING"))
                .andExpect(jsonPath("$.failure.category").value("MISSING_REQUIRED_SLOT"))
                .andExpect(jsonPath("$.failure.retryable").value(true))
                .andExpect(jsonPath("$.failure.suggestedAction").value("CTA 슬롯을 보완한 뒤 다시 기획을 진행해 주세요."));

        mockMvc.perform(get("/api/v1/projects/{projectId}/generations/{generationRequestId}", fixture.projectId, fixture.generationRequestId)
                        .with(authentication(principal)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.generationStatus").value("FAILED"))
                .andExpect(jsonPath("$.failure.stage").value("GENERATION"))
                .andExpect(jsonPath("$.failure.source").value("generation_runtime"))
                .andExpect(jsonPath("$.failure.code").value("GENERATION_RETRYABLE_ERROR"))
                .andExpect(jsonPath("$.failure.retryable").value(true));
    }

    private RequestPostProcessor authentication(UserPrincipal principal) {
        return Objects.requireNonNull(SecurityMockMvcRequestPostProcessors.authentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities())
        ));
    }

    private record JourneyFixture(
            UUID userId,
            UUID projectId,
            UUID benchmarkSubmissionId,
            UUID benchmarkAnalysisId,
            UUID referenceSelectionId,
            UUID intakeSubmissionId,
            UUID productFactSheetId,
            UUID planningSessionId,
            UUID briefVersionId,
            UUID generationRequestId
    ) {
        private static JourneyFixture create() {
            return new JourneyFixture(
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    UUID.randomUUID()
            );
        }

        private UserPrincipal principal() {
            return UserPrincipal.createFromToken(userId, "user@test.com", Collections.emptyList());
        }

        private ProjectDetailResponse createdProjectResponse() {
            return new ProjectDetailResponse(
                    projectId,
                    userId,
                    "CREATED",
                    "PROJECT_CREATED",
                    null,
                    "Agent Test",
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
            );
        }

        private ProjectDetailResponse projectFailureResponse() {
            return new ProjectDetailResponse(
                    projectId,
                    userId,
                    "PLANNING_IN_PROGRESS",
                    "PLANNING",
                    "PRODUCT_PROMOTION",
                    "Agent Test",
                    "https://www.youtube.com/shorts/demo123",
                    briefVersionId,
                    "project-workflow-id",
                    "run-1",
                    "PLANNING_SLOT_OPEN",
                    "CTA 슬롯이 비어 있습니다.",
                    "REVIEW_READY",
                    null,
                    "CTA 보완 후 다시 진행이 필요합니다.",
                    new FailureSurfaceResponse(
                            "PLANNING",
                            "MISSING_REQUIRED_SLOT",
                            "CTA 슬롯이 비어 있어 planning을 닫을 수 없습니다.",
                            true,
                            "CTA 슬롯을 보완한 뒤 다시 기획을 진행해 주세요.",
                            "planning_bridge",
                            LocalDateTime.now(),
                            "PLANNING_SLOT_OPEN",
                            "CTA 슬롯이 비어 있습니다."
                    ),
                    LocalDateTime.now(),
                    LocalDateTime.now()
            );
        }

        private BenchmarkSubmissionResponse benchmarkSubmissionResponse() {
            return new BenchmarkSubmissionResponse(
                    projectId,
                    benchmarkSubmissionId,
                    "https://www.youtube.com/shorts/demo123",
                    "https://www.youtube.com/shorts/demo123",
                    "YOUTUBE",
                    "SUBMITTED",
                    List.of("hook", "subtitle_style"),
                    "BENCHMARK_ANALYSIS_IN_PROGRESS",
                    "BENCHMARK_ANALYSIS",
                    LocalDateTime.now()
            );
        }

        private BenchmarkAnalysisResponse benchmarkAnalysisResponse() {
            return new BenchmarkAnalysisResponse(
                    projectId,
                    benchmarkSubmissionId,
                    benchmarkAnalysisId,
                    "COMPLETED",
                    "COMPLETED",
                    true,
                    "temporal.benchmark.v2",
                    "PRODUCT_PROMOTION",
                    "첫 1초 안에 청소기 무게 차이를 보여준다",
                    "빠른 템포",
                    "강한 키워드 자막",
                    "밝은 톤 내레이션",
                    "문제-해결-CTA 구조",
                    "20~30대 1인가구",
                    List.of("문제 제기 직후 비교 컷"),
                    List.of("원본 문구 반복"),
                    Map.of("hook_density", "high"),
                    Map.of("story_arc", "problem-solution"),
                    Map.of("risk_level", "low"),
                    Map.of("analysis_source", "fixture"),
                    List.of("hook", "subtitle_style"),
                    "REFERENCE_SELECTION_READY",
                    "REFERENCE_SELECTION",
                    LocalDateTime.now()
            );
        }

        private ReferenceSelectionResponse referenceSelectionResponse() {
            return new ReferenceSelectionResponse(
                    projectId,
                    referenceSelectionId,
                    benchmarkAnalysisId,
                    List.of("structure", "subtitle_style"),
                    "구조와 자막 리듬은 참고",
                    "INTAKE_READY",
                    "INTAKE_FORM",
                    LocalDateTime.now()
            );
        }

        private CategorySelectionResponse categorySelectionResponse() {
            return new CategorySelectionResponse(
                    projectId,
                    "PRODUCT_PROMOTION",
                    "INTAKE_READY",
                    "INTAKE_FORM"
            );
        }

        private SubmitIntakeRequest submitIntakeRequest() {
            return new SubmitIntakeRequest(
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
        }

        private IntakeResponse intakeResponse() {
            return new IntakeResponse(
                    projectId,
                    intakeSubmissionId,
                    1,
                    "PRODUCT_PROMOTION",
                    "SUBMITTED",
                    Map.of("product_name", "에어슬림 무선 청소기"),
                    Map.of("required_fields_completed", true),
                    productFactSheetId,
                    Map.of("product_name", "에어슬림 무선 청소기", "cta_goal", "상세페이지 클릭 유도"),
                    "PLANNING_READY",
                    "PLANNING",
                    LocalDateTime.now()
            );
        }

        private PlanningResponse waitingPlanningResponse() {
            return planningResponse(
                    "WAITING_FOR_USER",
                    "PLANNING_IN_PROGRESS",
                    Map.of(
                            "required_slots", List.of("hook_point", "story_direction", "core_message", "target_reaction", "cta_goal"),
                            "missing_slots", List.of("hook_point", "story_direction"),
                            "filled_slots", List.of("core_message", "target_reaction"),
                            "supporting_slots", Map.of("upload_platforms", List.of("YOUTUBE", "INSTAGRAM"))
                    ),
                    false
            );
        }

        private PlanningResponse readyPlanningResponse() {
            return planningResponse(
                    "READY_FOR_APPROVAL",
                    "BRIEF_REVIEW_READY",
                    Map.of(
                            "required_slots", List.of("hook_point", "story_direction", "core_message", "target_reaction", "cta_goal"),
                            "missing_slots", List.of(),
                            "filled_slots", List.of("hook_point", "story_direction", "core_message", "target_reaction", "cta_goal"),
                            "supporting_slots", Map.of("upload_platforms", List.of("YOUTUBE", "INSTAGRAM"))
                    ),
                    true
            );
        }

        private PlanningResponse revisionPlanningResponse() {
            return planningResponse(
                    "WAITING_FOR_USER",
                    "PLANNING_IN_PROGRESS",
                    Map.of(
                            "required_slots", List.of("hook_point", "story_direction", "core_message", "target_reaction", "cta_goal"),
                            "missing_slots", List.of("cta_goal"),
                            "reopened_slots", List.of("cta_goal"),
                            "requested_values", Map.of("cta_goal", "상세페이지 클릭을 더 직접적으로 유도"),
                            "revision_summary", "CTA를 더 직접적으로 보완 중"
                    ),
                    false
            );
        }

        private PlanningResponse planningResponse(
                String planningStatus,
                String projectStatus,
                Map<String, Object> canonicalSlotState,
                boolean readyForApproval
        ) {
            return new PlanningResponse(
                    projectId,
                    planningSessionId,
                    planningStatus,
                    "initial",
                    "planning 요약",
                    List.of(Map.of(
                            "angle_id", "angle_problem_first",
                            "title", "문제 제기 후 빠른 제품 노출형",
                            "summary", "문제 제기를 먼저 보여준 뒤 제품 해결을 연결한다",
                            "recommended", true
                    )),
                    List.of(Map.of(
                            "decision_id", "hook_style",
                            "title", "훅 방향",
                            "required", true
                    )),
                    List.of(),
                    canonicalSlotState,
                    Map.of(
                        "winning_angle", Map.of("title", "문제 제기 후 빠른 제품 노출형"),
                        "quality_scores", Map.of("overall", 0.92)
                    ),
                    Map.of(
                            "selection_profile", "problem_first",
                            "winning_angle", Map.of("title", "문제 제기 후 빠른 제품 노출형")
                    ),
                    Map.of("slot_coverage", readyForApproval ? 1.0 : 0.6),
                    Map.of("total_latency_ms", readyForApproval ? 1200 : 1500),
                    List.of(new PlanningMessageResponse(
                            UUID.randomUUID(),
                            "assistant",
                            "system_summary",
                            "planning 요약",
                            null,
                            LocalDateTime.now()
                    )),
                    readyForApproval,
                    null,
                    projectStatus,
                    "PLANNING"
            );
        }

        private BriefSummaryResponse briefSummaryResponse() {
            return new BriefSummaryResponse(
                    briefVersionId,
                    1,
                    "REVIEW_READY",
                    "temporal_planning",
                    "에어슬림 무선 청소기 브리프",
                    "문제 제기 후 즉시 해결 제안",
                    null,
                    LocalDateTime.now(),
                    LocalDateTime.now()
            );
        }

        private BriefDetailResponse briefReadyResponse() {
            return new BriefDetailResponse(
                    projectId,
                    briefVersionId,
                    1,
                    "REVIEW_READY",
                    "temporal_planning",
                    "에어슬림 무선 청소기 브리프",
                    Map.of("hook_direction", "문제 제기 후 즉시 제품 전환"),
                    Map.of("subtitle_style", "강한 키워드 자막"),
                    Map.of("risk_level", "low"),
                    "문제 제기 후 즉시 해결 제안",
                    null,
                    null,
                    "BRIEF_REVIEW_READY",
                    "BRIEF_REVIEW",
                    LocalDateTime.now(),
                    LocalDateTime.now()
            );
        }

        private BriefDetailResponse briefApprovedResponse() {
            return new BriefDetailResponse(
                    projectId,
                    briefVersionId,
                    1,
                    "APPROVED",
                    "temporal_planning",
                    "에어슬림 무선 청소기 브리프",
                    Map.of("hook_direction", "문제 제기 후 즉시 제품 전환"),
                    Map.of("subtitle_style", "강한 키워드 자막"),
                    Map.of("risk_level", "low"),
                    "문제 제기 후 즉시 해결 제안",
                    userId,
                    LocalDateTime.now(),
                    "GENERATION_READY",
                    "GENERATION",
                    LocalDateTime.now(),
                    LocalDateTime.now()
            );
        }

        private BriefDetailResponse briefRevisionRequestedResponse() {
            return new BriefDetailResponse(
                    projectId,
                    briefVersionId,
                    1,
                    "REVIEW_READY",
                    "temporal_planning",
                    "에어슬림 무선 청소기 브리프",
                    Map.of("hook_direction", "문제 제기 후 즉시 제품 전환"),
                    Map.of("subtitle_style", "강한 키워드 자막"),
                    Map.of("risk_level", "low"),
                    "CTA를 더 직접적으로 보완 중",
                    null,
                    null,
                    "PLANNING_IN_PROGRESS",
                    "PLANNING",
                    LocalDateTime.now(),
                    LocalDateTime.now()
            );
        }

        private GenerationResponse generationPreparingResponse() {
            return new GenerationResponse(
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
            );
        }

        private GenerationResponse generationCompletedResponse() {
            return new GenerationResponse(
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
                            "qa_surface", Map.of(
                                    "quality_gate", Map.of("passed", true),
                                    "scorecard_preview", Map.of("overall_score", 0.91)
                            ),
                            "evaluation_trace", Map.of("prompt_contract", "aligned"),
                            "latency_trace", Map.of("total_latency_ms", 2700),
                            "generation_quality_review", Map.of("verdict", "품질 양호"),
                            "variant_bundle", Map.of("selected_variant_id", "balanced")
                    ),
                    "# script",
                    Map.of(
                            "quality_gate", Map.of("passed", true),
                            "scorecard_preview", Map.of("overall_score", 0.91)
                    ),
                    Map.of("prompt_contract", "aligned"),
                    Map.of("total_latency_ms", 2700),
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
            );
        }

        private GenerationResponse generationRevisionFocusedResponse() {
            return new GenerationResponse(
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
                            "production_surface", Map.of(
                                    "revision_focus", Map.of(
                                            "reopened_slots", List.of("cta_goal"),
                                            "scene_rewrite_targets", List.of("closing_scene"),
                                            "script_rewrite_targets", List.of("cta_line"),
                                            "requested_values", Map.of("cta_goal", "상세페이지 클릭을 더 직접적으로 유도")
                                    )
                            ),
                            "generation_strategy_context", Map.of(
                                    "revision_hints", Map.of(
                                            "reopened_slots", List.of("cta_goal"),
                                            "requested_values", Map.of("cta_goal", "상세페이지 클릭을 더 직접적으로 유도")
                                    )
                            )
                    ),
                    "# script",
                    Map.of(
                            "revision_focus", Map.of(
                                    "reopened_slots", List.of("cta_goal"),
                                    "requested_values", Map.of("cta_goal", "상세페이지 클릭을 더 직접적으로 유도")
                            )
                    ),
                    Map.of("revision_mode", "focused"),
                    Map.of("total_latency_ms", 3100),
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
            );
        }

        private GenerationResponse generationFailedResponse() {
            return new GenerationResponse(
                    projectId,
                    generationRequestId,
                    briefVersionId,
                    "FAILED",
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
                    "GENERATION_RETRYABLE_ERROR",
                    "scene rewrite 단계에서 응답이 비어 있습니다.",
                    new FailureSurfaceResponse(
                            "GENERATION",
                            "EMPTY_MODEL_OUTPUT",
                            "scene rewrite 단계에서 응답이 비어 있습니다.",
                            true,
                            "같은 브리프로 다시 생성을 시도하거나 revision note를 줄여서 재요청해 주세요.",
                            "generation_runtime",
                            LocalDateTime.now(),
                            "GENERATION_RETRYABLE_ERROR",
                            "scene rewrite 단계에서 응답이 비어 있습니다."
                    ),
                    "GENERATION_FAILED",
                    "GENERATION",
                    LocalDateTime.now(),
                    null,
                    LocalDateTime.now()
            );
        }
    }
}
