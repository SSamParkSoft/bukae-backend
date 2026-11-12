package com.java.bukae.project.controller;

import com.java.bukae.config.RateLimitConfig;
import com.java.bukae.config.SecurityConfig;
import com.java.bukae.project.dto.ProjectHistoryPlatform;
import com.java.bukae.project.dto.ProjectHistorySort;
import com.java.bukae.project.dto.response.CombinedHistoryItemResponse;
import com.java.bukae.project.dto.response.CombinedHistoryPageResponse;
import com.java.bukae.project.dto.response.ProjectHistoryItemResponse;
import com.java.bukae.project.dto.response.CommonReferenceAnalysisResponse;
import com.java.bukae.project.dto.response.CommonReferenceAnalysisSelectedReferencesResponse;
import com.java.bukae.project.service.HistoryService;
import com.java.bukae.project.service.CommonReferenceAnalysisService;
import com.java.bukae.security.handler.OAuth2AuthenticationFailureHandler;
import com.java.bukae.security.handler.OAuth2AuthenticationSuccessHandler;
import com.java.bukae.security.jwt.JwtAccessDeniedHandler;
import com.java.bukae.security.jwt.JwtAuthenticationEntryPoint;
import com.java.bukae.security.jwt.UserAccessTokenValidator;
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
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({HistoryController.class, HistoryCommonController.class})
@Import(SecurityConfig.class)
@TestPropertySource(properties = {
        "spring.security.oauth2.client.registration.google.client-id=dummy",
        "spring.security.oauth2.client.registration.google.client-secret=dummy",
        "app.cors.allowed-origins=http://localhost:3000"
})
class HistoryControllerTest {

    @Autowired
    private MockMvc mockMvc;

@MockitoBean
    private HistoryService historyService;
    @MockitoBean
    private CommonReferenceAnalysisService commonReferenceAnalysisService;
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
    private UserAccessTokenValidator userAccessTokenValidator;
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
    void explicitV2HistoryUsesOptInMapping() throws Exception {
        UUID owner = UUID.randomUUID();
        var principal = UserPrincipal.createFromToken(owner, "user@test.com", Collections.emptyList());
        given(historyService.getHistory(owner, null, ProjectHistorySort.NEWEST, null, null, false, 0, 5, true))
                .willReturn(new CombinedHistoryPageResponse(List.of(), 0, 5, false, false));
        mockMvc.perform(get("/api/v1/history").param("errorContract", "v2")
                        .with(authentication(new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        org.mockito.Mockito.verify(historyService).getHistory(owner, null, ProjectHistorySort.NEWEST, null, null, false, 0, 5, true);
    }

    @Test
    void getHistory_shouldReturnUnionFieldsWithoutHref() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID generationRequestId = UUID.randomUUID();
        UUID referenceAnalysisId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        UUID categoryId = UUID.randomUUID();
        UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com", Collections.emptyList());
        ProjectHistoryItemResponse project = new ProjectHistoryItemResponse(
                projectId, "프로젝트", "https://example.com/project", "https://storage/thumb",
                "대표 문구", 8.0, generationRequestId, "COMPLETED",
                LocalDateTime.now(), LocalDateTime.now(), "YOUTUBE", LocalDateTime.now(),
                "BETA", LocalDateTime.now().plusDays(10), 10, "ACTIVE");
        CombinedHistoryPageResponse response = new CombinedHistoryPageResponse(
                List.of(
                        new CombinedHistoryItemResponse(
                                CombinedHistoryItemResponse.ItemType.PROJECT,
                                projectId,
                                "COMPLETED",
                                LocalDateTime.now(),
                                project,
                                null),
                        new CombinedHistoryItemResponse(
                                CombinedHistoryItemResponse.ItemType.REFERENCE,
                                referenceAnalysisId,
                                "QUEUED",
                                LocalDateTime.now(),
                                null,
                                new CombinedHistoryItemResponse.ReferenceHistory(
                                        referenceAnalysisId,
                                        sourceId,
                                        "레퍼런스",
                                        "YOUTUBE",
                                        "video-1",
                                        com.java.bukae.project.entity.ReferenceAnalysisStatus.QUEUED,
                                        null,
                                        LocalDateTime.now(),
                                        LocalDateTime.now(),
                                        List.of(categoryId)))),
                2, 3, true, true);
        given(historyService.getHistory(userId, ProjectHistoryPlatform.YOUTUBE, ProjectHistorySort.OLDEST,
                null, null, false, 2, 3))
                .willReturn(response);

        mockMvc.perform(get("/api/v1/history")
                        .param("page", "2")
                        .param("size", "3")
                        .param("platform", "YOUTUBE")
                        .param("sort", "OLDEST")
                        .with(Objects.requireNonNull(authentication(
                                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities())))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].itemType").value("PROJECT"))
                .andExpect(jsonPath("$.items[0].project.generationRequestId").value(generationRequestId.toString()))
                .andExpect(jsonPath("$.items[0].project.mainText").value("대표 문구"))
                .andExpect(jsonPath("$.items[1].itemType").value("REFERENCE"))
                .andExpect(jsonPath("$.items[1].reference.referenceAnalysisId").value(referenceAnalysisId.toString()))
                .andExpect(jsonPath("$.items[1].reference.status").value("QUEUED"))
                .andExpect(jsonPath("$.items[1].reference.categoryIds[0]").value(categoryId.toString()))
                .andExpect(jsonPath("$.items[0].href").doesNotExist())
                .andExpect(jsonPath("$.page").value(2))
                .andExpect(jsonPath("$.size").value(3))
                .andExpect(jsonPath("$.totalElements").doesNotExist())
                .andExpect(jsonPath("$.totalPages").doesNotExist());
    }

    @Test
    void getHistory_shouldRequireAuthentication() throws Exception {
        mockMvc.perform(get("/api/v1/history"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void getHistory_forwardsItemTypeBeforePagination() throws Exception {
        UUID userId = UUID.randomUUID();
        UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com", Collections.emptyList());
        given(historyService.getHistory(userId, null, ProjectHistorySort.NEWEST, null,
                com.java.bukae.project.entity.HistoryItemType.REFERENCE, false, 1, 4))
                .willReturn(new CombinedHistoryPageResponse(List.of(), 1, 4, false, false));

        mockMvc.perform(get("/api/v1/history")
                        .param("itemType", "REFERENCE")
                        .param("page", "1")
                        .param("size", "4")
                        .with(authentication(new UsernamePasswordAuthenticationToken(
                                principal, null, principal.getAuthorities()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty());

        verify(historyService).getHistory(userId, null, ProjectHistorySort.NEWEST, null,
                com.java.bukae.project.entity.HistoryItemType.REFERENCE, false, 1, 4);
    }

    @Test
    void getHistory_shouldEmitIdeationContractVersionOnlyOnCommonItem() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID commonId = UUID.randomUUID();
        UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com", Collections.emptyList());
        CombinedHistoryItemResponse.CommonHistory legacyCommon = new CombinedHistoryItemResponse.CommonHistory(
                commonId, "Reference idea", List.of(UUID.randomUUID()), List.of(UUID.randomUUID()), List.of(),
                List.of("YOUTUBE"), com.java.bukae.project.entity.CommonReferenceAnalysisStatus.COMPLETED, null,
                LocalDateTime.now(), LocalDateTime.now(), List.of(), null,
                com.java.bukae.project.entity.CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1);
        CombinedHistoryItemResponse.CommonHistory metadataCommon = new CombinedHistoryItemResponse.CommonHistory(
                commonId, "Reference idea", legacyCommon.sourceIds(), legacyCommon.referenceAnalysisIds(), List.of(),
                List.of("YOUTUBE"), com.java.bukae.project.entity.CommonReferenceAnalysisStatus.COMPLETED, null,
                LocalDateTime.now(), LocalDateTime.now(), List.of(), null,
                com.java.bukae.project.entity.CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1, "memo");
        given(historyService.getHistory(userId, null, ProjectHistorySort.NEWEST,
                null, null, false, 0, 20))
                .willReturn(new CombinedHistoryPageResponse(List.of(new CombinedHistoryItemResponse(
                        CombinedHistoryItemResponse.ItemType.COMMON, commonId, "COMPLETED", LocalDateTime.now(),
                        null, null, legacyCommon)), 0, 20, false, false));
        given(historyService.getHistory(userId, null, ProjectHistorySort.NEWEST,
                null, null, true, 0, 20))
                .willReturn(new CombinedHistoryPageResponse(List.of(new CombinedHistoryItemResponse(
                        CombinedHistoryItemResponse.ItemType.COMMON, commonId, "COMPLETED", LocalDateTime.now(),
                        null, null, metadataCommon)), 0, 20, false, false));

        mockMvc.perform(get("/api/v1/history")
                        .param("size", "20")
                        .with(authentication(new UsernamePasswordAuthenticationToken(
                                principal, null, principal.getAuthorities()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].common.contractVersion")
                        .value(com.java.bukae.project.entity.CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1))
                .andExpect(jsonPath("$.items[0].common.selectedReferences").doesNotExist())
                .andExpect(jsonPath("$.items[0].common.memo").doesNotExist());

        mockMvc.perform(get("/api/v1/history")
                        .param("size", "20")
                        .param("includeMetadata", "true")
                        .with(authentication(new UsernamePasswordAuthenticationToken(
                                principal, null, principal.getAuthorities()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].common.memo").value("memo"));
    }

    @Test
    void retiredCommonCreateRoute_isNotMapped() throws Exception {
        UUID userId = UUID.randomUUID();
        UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com", Collections.emptyList());
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/history/common")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{\"items\":[]}")
                        .with(authentication(new UsernamePasswordAuthenticationToken(
                                principal, null, principal.getAuthorities()))))
                .andExpect(status().isNotFound());
    }

    @Test
    void commonDetail_addsSelectedReferencesOnlyForLiteralTrueOptIn() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID commonId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        UUID referenceId = UUID.randomUUID();
        UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com", Collections.emptyList());
        CommonReferenceAnalysisResponse legacy = new CommonReferenceAnalysisResponse(
                "reference-common-response.v3", commonId, List.of(sourceId, UUID.randomUUID()), null,
                com.java.bukae.project.entity.CommonReferenceAnalysisStatus.QUEUED, null, null,
                LocalDateTime.now(), LocalDateTime.now(), List.of());
        CommonReferenceAnalysisSelectedReferencesResponse optedIn = new CommonReferenceAnalysisSelectedReferencesResponse(
                legacy, null);
        given(commonReferenceAnalysisService.getOwned(userId, commonId)).willReturn(legacy);
        given(commonReferenceAnalysisService.getOwnedWithSelectedReferences(userId, commonId)).willReturn(optedIn);

        mockMvc.perform(get("/api/v1/history/common/{id}", commonId)
                        .param("includeSelectedReferences", "false")
                        .with(authentication(new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.selectedReferences").doesNotExist());
        mockMvc.perform(get("/api/v1/history/common/{id}", commonId)
                        .param("includeSelectedReferences", "true")
                        .with(authentication(new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.selectedReferences").value(org.hamcrest.Matchers.nullValue()));

        verify(commonReferenceAnalysisService).getOwned(userId, commonId);
        verify(commonReferenceAnalysisService).getOwnedWithSelectedReferences(userId, commonId);
    }
}
