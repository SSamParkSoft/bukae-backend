package com.java.bukae.project.ideation;

import com.java.bukae.project.controller.ReferenceIdeationController;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.java.bukae.config.RateLimitConfig;
import com.java.bukae.config.SecurityConfig;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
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
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ReferenceIdeationController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = {
        "spring.security.oauth2.client.registration.google.client-id=dummy",
        "spring.security.oauth2.client.registration.google.client-secret=dummy",
        "app.cors.allowed-origins=http://localhost:3000"
})
class ReferenceIdeationControllerTest {
    private static final String ROUTE = "/api/v1/reference-ideations";
    private static final UUID USER_ID = UUID.fromString("99999999-9999-4999-8999-999999999999");
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @MockitoBean ReferenceIdeationService service;
    @MockitoBean ReferenceIdeationArtifactUseService artifactUseService;
    @MockitoBean JwtAuthenticationEntryPoint entryPoint;
    @MockitoBean JwtAccessDeniedHandler accessDeniedHandler;
    @MockitoBean CustomOAuth2UserService oauthService;
    @MockitoBean OAuth2AuthenticationSuccessHandler oauthSuccess;
    @MockitoBean OAuth2AuthenticationFailureHandler oauthFailure;
    @MockitoBean HttpCookieOAuth2AuthorizationRequestRepository oauthRepository;
    @MockitoBean org.springframework.security.oauth2.client.registration.ClientRegistrationRepository clientRegistrations;
    @MockitoBean RateLimitConfig rateLimitConfig;
    @MockitoBean UserAccessTokenValidator tokenValidator;
    @MockitoBean com.java.bukae.common.notification.SlackWebhookService slack;
    private ReferenceIdeationResponse queued;

    @MockitoBean
    private com.java.bukae.project.admission.PublicAdmissionCoordinator admissionCoordinator;

    @BeforeEach
    void setUp() throws Exception {
        given(admissionCoordinator.admit(any(), any(), any(), any(), any())).willAnswer(invocation ->
                ((java.util.function.Supplier<?>) invocation.getArgument(4)).get());
        Bucket bucket = mock(Bucket.class);
        given(bucket.tryConsume(1)).willReturn(true);
        given(rateLimitConfig.resolveBucket()).willReturn(bucket);
        willAnswer(invocation -> {
            ((HttpServletResponse) invocation.getArgument(1)).sendError(401);
            return null;
        }).given(entryPoint).commence(any(), any(), any());
        queued = mapper.readValue(fixture("response-queued.json"), ReferenceIdeationResponse.class);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"", "v1", "V2", "v2"})
    void coalescedCreateRetainsLegacyFailureForEachNonOptedInCaller(String contract) throws Exception {
        var analysis = com.java.bukae.project.entity.CommonReferenceAnalysis.createReferenceIdeation(USER_ID, List.of(), "same");
        analysis.fail(com.java.bukae.project.entity.ReferenceFailure.MODEL_OUTPUT_INVALID);
        var shared = ReferenceIdeationResponse.from(analysis, List.of(), false, true);
        org.mockito.Mockito.doReturn(shared).when(admissionCoordinator).admit(any(), any(), any(), any(), any());
        var request = post(ROUTE).with(auth()).header("Idempotency-Key", "same")
                .contentType(APPLICATION_JSON).content(fixture("create-request-valid.json"));
        if (!contract.isEmpty()) request.param("errorContract", contract);
        mvc.perform(request).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.failure.code").value("v2".equals(contract) ? "MODEL_OUTPUT_INVALID" : "INTERNAL"))
                .andExpect(jsonPath("$.failure.retryable").value("v2".equals(contract)));
    }

    @Test
    void explicitV2RoutesCreateDetailAndHistory() throws Exception {
        var analysis = com.java.bukae.project.entity.CommonReferenceAnalysis.createReferenceIdeation(USER_ID, List.of(), "v2");
        analysis.fail(com.java.bukae.project.entity.ReferenceFailure.PROVIDER_TEMPORARY_ERROR);
        var failed = ReferenceIdeationResponse.from(analysis, List.of(), false, true);
        UUID id = UUID.randomUUID();
        given(service.admit(eq(USER_ID), any(), eq("v2"), eq(true))).willReturn(failed);
        given(service.getOwned(USER_ID, id, true)).willReturn(failed);
        given(service.listOwned(USER_ID, 20, 0, true)).willReturn(new ReferenceIdeationHistoryResponse(
                ReferenceIdeationHistoryResponse.SCHEMA_VERSION, List.of(failed), 20, 0, false));
        mvc.perform(post(ROUTE).param("errorContract", "v2").with(auth()).header("Idempotency-Key", "v2")
                        .contentType(APPLICATION_JSON).content(fixture("create-request-valid.json")))
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.failure.code").value("PROVIDER_TEMPORARY_ERROR"))
                .andExpect(jsonPath("$.failure.retryable").value(true));
        mvc.perform(get(ROUTE + "/{id}", id).param("errorContract", "v2").with(auth()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.failure.code").value("PROVIDER_TEMPORARY_ERROR"));
        mvc.perform(get(ROUTE).param("errorContract", "v2").with(auth()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].failure.retryable").value(true));
        verify(service).admit(eq(USER_ID), any(), eq("v2"), eq(true));
        verify(service).getOwned(USER_ID, id, true);
        verify(service).listOwned(USER_ID, 20, 0, true);
    }

    @Test
    void createUses202AndPreservesOrderedSelections() throws Exception {
        given(service.admit(eq(USER_ID), any(), eq("ideation-create"), eq(true))).willReturn(queued);
        mvc.perform(post(ROUTE).with(auth()).header("Idempotency-Key", "ideation-create")
                        .contentType(APPLICATION_JSON).content(fixture("create-request-valid.json")))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.schemaVersion").value("reference-ideation-response.v1"))
                .andExpect(jsonPath("$.referenceIdeationId").value(queued.referenceIdeationId().toString()))
                .andExpect(jsonPath("$.commonAnalysisId").doesNotExist());
        var selection = ArgumentCaptor.forClass(CreateReferenceIdeationRequest.class);
        verify(service).admit(eq(USER_ID), selection.capture(), eq("ideation-create"), eq(true));
        assertThat(selection.getValue()).isEqualTo(mapper.readValue(fixture("create-request-valid.json"), CreateReferenceIdeationRequest.class));
    }

    @Test
    void closedRequestRejectsUnknownRootAndNestedKeysWithBootMapper() throws Exception {
        ObjectNode extraRoot = (ObjectNode) mapper.readTree(fixture("create-request-valid.json"));
        extraRoot.put("target", "허용하지 않는 조건");
        ObjectNode extraSource = (ObjectNode) mapper.readTree(fixture("create-request-valid.json"));
        ((ObjectNode) extraSource.path("sources").get(0)).put("videoSummary", "클라이언트 요약 주입");
        for (ObjectNode body : List.of(extraRoot, extraSource)) rejectBody(body.toString());
        verifyNoInteractions(service);
    }

    @Test
    void invalidCardinalityNullsAndAbbreviatedUuidAreRejectedBeforeAdmission() throws Exception {
        ObjectNode body = (ObjectNode) mapper.readTree(fixture("create-request-valid.json"));
        ((ObjectNode) body.path("sources").get(0)).put("sourceId", "1-1-1-1-1");
        for (String json : List.of("null", "{}", "{\"sources\":[]}", "{\"sources\":[null,null]}", body.toString())) rejectBody(json);
        verifyNoInteractions(service);
    }

    @Test
    void missingIdempotencyKeyDoesNotAdmit() throws Exception {
        mvc.perform(post(ROUTE).with(auth()).contentType(APPLICATION_JSON).content(fixture("create-request-valid.json")))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void allNewRoutesRequireAuthentication() throws Exception {
        mvc.perform(post(ROUTE).header("Idempotency-Key", "auth-test").contentType(APPLICATION_JSON)
                .content(fixture("create-request-valid.json"))).andExpect(status().isUnauthorized());
        mvc.perform(get(ROUTE)).andExpect(status().isUnauthorized());
        mvc.perform(get(ROUTE + "/" + queued.referenceIdeationId())).andExpect(status().isUnauthorized());
        mvc.perform(post(ROUTE + "/" + queued.referenceIdeationId() + "/artifacts/use")
                .contentType(APPLICATION_JSON).content("{\"artifactType\":\"PROMPT\"}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
        verifyNoInteractions(artifactUseService);
    }

    @Test
    void detailUsesAuthenticatedOwnerAndUnknownIdStays404() throws Exception {
        UUID id = queued.referenceIdeationId();
        given(service.getOwned(USER_ID, id)).willReturn(queued);
        mvc.perform(get(ROUTE + "/" + id).with(auth())).andExpect(status().isOk())
                .andExpect(jsonPath("$.schemaVersion").value("reference-ideation-response.v1"))
                .andExpect(jsonPath("$.promptAvailable").value(false))
                .andExpect(jsonPath("$.reportAvailable").value(false));
        given(service.getOwned(USER_ID, id)).willThrow(new BusinessException(ErrorCode.REFERENCE_IDEATION_NOT_FOUND));
        mvc.perform(get(ROUTE + "/" + id).with(auth())).andExpect(status().isNotFound());
    }

    @Test
    void artifactUseUsesCanonicalIdAndClosedRequestBody() throws Exception {
        UUID id = queued.referenceIdeationId();
        var response = new ReferenceIdeationArtifactUseResponse(
                id,
                com.java.bukae.project.dto.request.ReferenceArtifactUseRequest.ArtifactType.PROMPT,
                true);
        given(artifactUseService.useArtifact(eq(USER_ID), eq(id), any(), eq("unlock-key")))
                .willReturn(response);
        mvc.perform(post(ROUTE + "/" + id + "/artifacts/use").with(auth())
                        .header("Idempotency-Key", "unlock-key")
                        .contentType(APPLICATION_JSON)
                        .content("{\"artifactType\":\"PROMPT\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.commonAnalysisId").value(id.toString()))
                .andExpect(jsonPath("$.artifactType").value("PROMPT"))
                .andExpect(jsonPath("$.allowed").value(true));
        verify(artifactUseService).useArtifact(eq(USER_ID), eq(id), any(), eq("unlock-key"));
    }

    @Test
    void artifactUseRejectsUnknownBodyFieldsAndNonCanonicalIds() throws Exception {
        String body = "{\"artifactType\":\"PROMPT\",\"extra\":true}";
        mvc.perform(post(ROUTE + "/" + queued.referenceIdeationId() + "/artifacts/use").with(auth())
                        .header("Idempotency-Key", "unlock-invalid")
                        .contentType(APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
        mvc.perform(post(ROUTE + "/1/artifacts/use").with(auth())
                        .header("Idempotency-Key", "unlock-invalid")
                        .contentType(APPLICATION_JSON).content("{\"artifactType\":\"PROMPT\"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(artifactUseService);
    }

    @Test
    void artifactUseMissingKeyUsesExistingRequiredHeaderError() throws Exception {
        mvc.perform(post(ROUTE + "/" + queued.referenceIdeationId() + "/artifacts/use").with(auth())
                        .contentType(APPLICATION_JSON).content("{\"artifactType\":\"PROMPT\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_IDEMPOTENCY_KEY_REQUIRED"));
        verifyNoInteractions(artifactUseService);
    }

    @Test
    void artifactUseNullArtifactTypeUsesC001() throws Exception {
        for (String body : List.of(
                "{\"artifactType\":null}",
                "{\"artifactType\":0}",
                "{\"artifactType\":\"0\"}",
                "{\"artifactType\":[]}")) {
            mvc.perform(post(ROUTE + "/" + queued.referenceIdeationId() + "/artifacts/use").with(auth())
                            .header("Idempotency-Key", "unlock-invalid")
                            .contentType(APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("C001"));
        }
        verifyNoInteractions(artifactUseService);
    }

    @Test
    void historyUsesFrozenDefaultsAndRejectsOutOfRangePagination() throws Exception {
        given(service.listOwned(USER_ID, 20, 0)).willReturn(new ReferenceIdeationHistoryResponse(
                "reference-ideation-history.v1", List.of(queued), 20, 0, false));
        mvc.perform(get(ROUTE).with(auth())).andExpect(status().isOk())
                .andExpect(jsonPath("$.schemaVersion").value("reference-ideation-history.v1"))
                .andExpect(jsonPath("$.limit").value(20)).andExpect(jsonPath("$.offset").value(0));
        for (String limit : List.of("0", "101", "-1")) {
            mvc.perform(get(ROUTE).with(auth()).param("limit", limit)).andExpect(status().isBadRequest());
        }
        mvc.perform(get(ROUTE).with(auth()).param("offset", "-1")).andExpect(status().isBadRequest());
    }

    private void rejectBody(String body) throws Exception {
        mvc.perform(post(ROUTE).with(auth()).header("Idempotency-Key", "invalid")
                .contentType(APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
    }

    private RequestPostProcessor auth() {
        UserPrincipal principal = UserPrincipal.createFromToken(USER_ID, "fixture@example.invalid", List.of());
        return authentication(new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }

    private String fixture(String name) throws IOException {
        try (var stream = Objects.requireNonNull(getClass().getResourceAsStream("/contracts/reference-ideation-public-v1/fixtures/" + name))) {
            return new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
    }
}
