package com.java.bukae.project.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.github.victools.jsonschema.generator.*;
import com.github.victools.jsonschema.module.jackson.JacksonModule;
import com.github.victools.jsonschema.module.jakarta.validation.JakartaValidationModule;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.dto.response.*;
import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import com.java.bukae.project.dto.ProjectHistoryPlatform;
import com.java.bukae.project.ideation.*;
import com.java.bukae.project.service.ReferenceIntelligenceService;
import com.java.bukae.security.mcp.McpRequestPrincipal;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.server.McpStatelessServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.json.schema.jackson2.DefaultJsonSchemaValidator;
import jakarta.validation.Validation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class ReferenceReadToolsTest {
    private final ObjectMapper mapper = JsonMapper.builder().findAndAddModules().build();
    private final ReferenceIntelligenceService analyses = mock(ReferenceIntelligenceService.class);
    private final com.java.bukae.project.service.ReferencePlanningGuideService planning = mock(com.java.bukae.project.service.ReferencePlanningGuideService.class);
    private final ReferenceIdeationService ideations = mock(ReferenceIdeationService.class);
    private final UUID owner = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private final UUID id = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    private List<SyncToolSpecification> tools;
    private McpTransportContext context;

    @BeforeEach
    void setUp() {
        var generator = new SchemaGenerator(new SchemaGeneratorConfigBuilder(mapper,
                SchemaVersion.DRAFT_2020_12, OptionPreset.PLAIN_JSON)
                .with(new JacksonModule()).with(new JakartaValidationModule())
                .with(Option.NULLABLE_FIELDS_BY_DEFAULT, Option.NULLABLE_ARRAY_ITEMS_ALLOWED).build());
        var limits = new McpReadLimits();
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            tools = new ArrayList<>(new ReferenceAnalysisTools(analyses, mapper, generator, factory.getValidator(), limits).specifications());
            tools.addAll(new ReferenceIdeationTools(ideations, mapper, generator, factory.getValidator(), limits).specifications());
            tools.addAll(new ReferencePlanningTools(planning, mapper, generator, factory.getValidator(), limits).specifications());
        }
        context = McpTransportContext.create(Map.of(McpRequestPrincipal.ATTRIBUTE,
                new McpRequestPrincipal(owner, "client", UUID.randomUUID(), "grant", Set.of("reference:read"))));
    }

    @Test
    void planningGuidePreservesSharedTextAndDirectsExplicitPublicResultRetrieval() {
        var guide = new ReferencePlanningGuideResponse("reference-analysis-planning-guide.v1", "한글 지침\n원본");
        when(planning.getGuide(owner, id)).thenReturn(guide);
        var result = call("get_reference_planning_guide", Map.of("analysisId", id.toString()));
        assertThat(result.isError()).isFalse();
        var body = tree(result);
        assertThat(body.path("data").path("referenceAnalysisId").asText()).isEqualTo(id.toString());
        assertThat(body.path("data").path("version").asText()).isEqualTo(guide.version());
        assertThat(body.path("data").path("instructions").asText()).isEqualTo(guide.instructions());
        assertThat(body.path("nextRetrieval").asText()).contains("get_reference_analysis", "videoSummary",
                "transcriptSegments", "scenes", "frameworkStages", "지어내지");
        assertThat(body.path("partial").asBoolean()).isFalse();
        verify(planning).getGuide(owner, id);
        verifyNoInteractions(analyses, ideations);
    }

    @Test
    void planningGuideRejectsUntrustedInputScopeAndOversizeWithoutTruncatingInstructions() {
        for (var invalid : List.of(Map.<String, Object>of(), Map.<String, Object>of("analysisId", "bad"),
                Map.<String, Object>of("analysisId", id.toString(), "userId", owner.toString()))) {
            assertThat(error(call("get_reference_planning_guide", invalid))).isEqualTo(ErrorCode.INVALID_INPUT_VALUE.getCode());
        }
        context = McpTransportContext.create(Map.of(McpRequestPrincipal.ATTRIBUTE,
                new McpRequestPrincipal(owner, "client", UUID.randomUUID(), "grant", Set.of("reference:analysis:create"))));
        assertThat(error(call("get_reference_planning_guide", Map.of("analysisId", id.toString())))).isEqualTo(ErrorCode.ACCESS_DENIED.getCode());
        verifyNoInteractions(planning);
        context = McpTransportContext.create(Map.of(McpRequestPrincipal.ATTRIBUTE,
                new McpRequestPrincipal(owner, "client", UUID.randomUUID(), "grant", Set.of("reference:read"))));
        when(planning.getGuide(owner, id)).thenReturn(new ReferencePlanningGuideResponse("v", "한".repeat(24 * 1024)));
        assertThat(error(call("get_reference_planning_guide", Map.of("analysisId", id.toString())))).isEqualTo("RESPONSE_TOO_LARGE");
    }

    @Test
    void planningGuideSharesReadLimitAndPreservesPlanDenial() {
        when(planning.getGuide(owner, id)).thenThrow(new BusinessException(ErrorCode.PRO_SUBSCRIPTION_REQUIRED));
        for (int i = 0; i < 60; i++) {
            assertThat(error(call("get_reference_planning_guide", Map.of("analysisId", id.toString()))))
                    .isEqualTo(ErrorCode.PRO_SUBSCRIPTION_REQUIRED.getCode());
        }
        var denied = call("get_reference_analysis", Map.of("analysisId", id.toString()));
        assertThat(tree(denied).path("code").asText()).isEqualTo("RATE_LIMITED");
        verifyNoInteractions(analyses);
    }

    @Test
    void rateIsSharedAcrossToolsAndConnectionsForTheSameUser() {
        when(analyses.history(owner, 0, 20, null, "CREATED_AT_DESC", null, null))
                .thenReturn(new ReferenceAnalysisHistoryPageResponse(List.of(), 0, 20, 0, 0, false, false));
        when(ideations.listOwned(owner, 20, 0)).thenReturn(new ReferenceIdeationHistoryResponse(
                ReferenceIdeationHistoryResponse.SCHEMA_VERSION, List.of(), 20, 0, false));
        for (int i = 0; i < 60; i++) {
            context = McpTransportContext.create(Map.of(McpRequestPrincipal.ATTRIBUTE,
                    new McpRequestPrincipal(owner, "client-" + i, UUID.randomUUID(), "grant-" + i, Set.of("reference:read"))));
            assertThat(call(i % 2 == 0 ? "list_reference_analyses" : "list_reference_ideations", Map.of()).isError()).isFalse();
        }
        clearInvocations(analyses, ideations);
        var denied = call("get_reference_analysis", Map.of("analysisId", id.toString()));
        assertThat(denied.isError()).isTrue();
        assertThat(tree(denied).path("code").asText()).isEqualTo("RATE_LIMITED");
        assertThat(tree(denied).path("retryable").asBoolean()).isTrue();
        assertThat(error(call("get_reference_analysis", Map.of("analysisId", "invalid"))))
                .isEqualTo(ErrorCode.INVALID_INPUT_VALUE.getCode());
        context = McpTransportContext.EMPTY;
        assertThat(error(call("list_reference_analyses", Map.of()))).isEqualTo(ErrorCode.LOGIN_REQUIRED.getCode());
        verifyNoInteractions(analyses, ideations);
    }

    @Test
    void globalCallbackCapRejectsFifthAndReleasesPermitsOnSuccessAndFailure() throws Exception {
        var entered = new java.util.concurrent.CountDownLatch(4);
        var release = new java.util.concurrent.CountDownLatch(1);
        when(analyses.history(owner, 0, 20, null, "CREATED_AT_DESC", null, null)).thenAnswer(invocation -> {
            entered.countDown();
            if (!release.await(10, java.util.concurrent.TimeUnit.SECONDS)) throw new IllegalStateException("timeout");
            return new ReferenceAnalysisHistoryPageResponse(List.of(), 0, 20, 0, 0, false, false);
        });
        try (var executor = java.util.concurrent.Executors.newFixedThreadPool(4)) {
            var pending = new ArrayList<java.util.concurrent.Future<McpSchema.CallToolResult>>();
            try {
                for (int i = 0; i < 4; i++) pending.add(executor.submit(() -> call("list_reference_analyses", Map.of())));
                assertThat(entered.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
                var otherUser = McpTransportContext.create(Map.of(McpRequestPrincipal.ATTRIBUTE,
                        new McpRequestPrincipal(UUID.randomUUID(), "other-client", UUID.randomUUID(), "other-grant", Set.of("reference:read"))));
                var busy = tools.get(2).callHandler().apply(otherUser, new McpSchema.CallToolRequest("list_reference_ideations", Map.of()));
                assertThat(busy.isError()).isTrue();
                assertThat(tree(busy).path("code").asText()).isEqualTo("BUSY");
                assertThat(tree(busy).path("retryable").asBoolean()).isTrue();
                verifyNoInteractions(ideations);
            } finally { release.countDown(); }
            for (var future : pending) assertThat(future.get(5, java.util.concurrent.TimeUnit.SECONDS).isError()).isFalse();
        }
        when(ideations.listOwned(owner, 20, 0)).thenThrow(new BusinessException(ErrorCode.ACCESS_DENIED));
        for (int i = 0; i < 5; i++) {
            assertThat(error(call("list_reference_ideations", Map.of()))).isEqualTo(ErrorCode.ACCESS_DENIED.getCode());
        }
        doThrow(new IllegalStateException("private database failure")).when(ideations).listOwned(owner, 20, 0);
        for (int i = 0; i < 5; i++) assertThat(error(call("list_reference_ideations", Map.of()))).isEqualTo("INTERNAL");
        assertThat(call("list_reference_analyses", Map.of()).isError()).isFalse();
    }

    @Test
    void registersReadOnlyToolsWithClosedInputs() {
        assertThat(tools).extracting(value -> value.tool().name()).containsExactly(
                "list_reference_analyses", "get_reference_analysis", "list_reference_ideations", "get_reference_ideation", "get_reference_planning_guide");
        tools.forEach(tool -> {
            assertThat(tool.tool().annotations().readOnlyHint()).isTrue();
            assertThat(tool.tool().inputSchema().get("additionalProperties")).isEqualTo(false);
        });
    }

    @Test
    void advertisedSchemasRejectExplicitNullJustLikeRuntimeButAllowOmittedOptionals() {
        var schemaValidator = new DefaultJsonSchemaValidator(mapper);
        var listSchema = tools.getFirst().tool().inputSchema();
        assertThat(schemaValidator.validate(listSchema, Map.of()).valid()).isTrue();
        var explicitNull = new LinkedHashMap<String, Object>();
        for (String field : List.of("page", "platform")) {
            explicitNull.clear();
            explicitNull.put(field, null);
            assertThat(schemaValidator.validate(listSchema, explicitNull).valid()).isFalse();
            assertThat(error(call("list_reference_analyses", explicitNull))).isEqualTo(ErrorCode.INVALID_INPUT_VALUE.getCode());
        }
        var sectionsNull = new LinkedHashMap<String, Object>();
        sectionsNull.put("analysisId", id.toString());
        sectionsNull.put("sections", Arrays.asList((Object) null));
        assertThat(schemaValidator.validate(tools.get(1).tool().inputSchema(), sectionsNull).valid()).isFalse();
        assertThat(error(call("get_reference_analysis", sectionsNull))).isEqualTo(ErrorCode.INVALID_INPUT_VALUE.getCode());
        verifyNoInteractions(analyses, ideations);
    }

    @Test
    void principalAndScopeAreRequiredBeforeServicesRun() {
        context = McpTransportContext.EMPTY;
        assertThat(error(call("list_reference_analyses", Map.of()))).isEqualTo(ErrorCode.LOGIN_REQUIRED.getCode());
        context = McpTransportContext.create(Map.of(McpRequestPrincipal.ATTRIBUTE,
                new McpRequestPrincipal(owner, "client", UUID.randomUUID(), "grant", Set.of())));
        assertThat(error(call("list_reference_ideations", Map.of()))).isEqualTo(ErrorCode.ACCESS_DENIED.getCode());
        verifyNoInteractions(analyses, ideations);
    }

    @Test
    void rejectsUnknownFieldsCoercionBoundsMalformedUuidAndSectionsBeforeService() {
        for (Map<String, Object> invalid : List.<Map<String, Object>>of(Map.of("userId", owner.toString()), Map.of("page", "1"),
                Map.of("page", 1.5), Map.of("page", -1), Map.of("pageSize", 0), Map.of("pageSize", 21),
                Map.of("page", Integer.MAX_VALUE / 20 + 1),
                Map.of("platform", "BOGUS"), Map.of("platform", "youtube"), Map.of("platform", 0), Map.of("platform", List.of("YOUTUBE")),
                Map.of("status", "BOGUS"), Map.of("sort", "BOGUS"), Map.of("status", 0), Map.of("sort", 0))) {
            assertThat(new DefaultJsonSchemaValidator(mapper).validate(tools.getFirst().tool().inputSchema(), invalid).valid())
                    .as(invalid.toString()).isFalse();
            assertThat(error(call("list_reference_analyses", invalid))).isEqualTo(ErrorCode.INVALID_INPUT_VALUE.getCode());
        }
        for (Map<String, Object> invalid : List.<Map<String, Object>>of(
                Map.of("analysisId", id.toString(), "sections", List.of("prompt")),
                Map.of("analysisId", id.toString(), "sections", List.of(0)),
                Map.of("analysisId", id.toString(), "sections", Arrays.asList((Object) null)),
                Map.of("analysisId", id.toString(), "sections", List.of("scenes", "scenes")))) {
            assertThat(new DefaultJsonSchemaValidator(mapper).validate(tools.get(1).tool().inputSchema(), invalid).valid())
                    .as(invalid.toString()).isFalse();
            assertThat(error(call("get_reference_analysis", invalid))).isEqualTo(ErrorCode.INVALID_INPUT_VALUE.getCode());
        }
        // M0의 공용 생성기는 Java @Pattern을 광고하지 않는다. 실제 UUID 경계는 Bean Validation이 보장한다.
        assertThat(error(call("list_reference_analyses", Map.of("categoryId", "1-1-1-1-1"))))
                .isEqualTo(ErrorCode.INVALID_INPUT_VALUE.getCode());
        assertThat(error(call("get_reference_analysis", Map.of("analysisId", "1-1-1-1-1"))))
                .isEqualTo(ErrorCode.INVALID_INPUT_VALUE.getCode());
        assertThat(error(call("list_reference_ideations", Map.of("offset", Integer.MAX_VALUE))))
                .isEqualTo(ErrorCode.INVALID_INPUT_VALUE.getCode());
        assertThat(error(call("list_reference_ideations", Map.of("limit", 21))))
                .isEqualTo(ErrorCode.INVALID_INPUT_VALUE.getCode());
        verifyNoInteractions(analyses, ideations);
    }

    @Test
    void listUsesVerifiedOwnerAndDefaultsPreservingPagination() {
        when(analyses.history(owner, 0, 20, null, "CREATED_AT_DESC", null, null))
                .thenReturn(new ReferenceAnalysisHistoryPageResponse(List.of(), 0, 20, 41, 3, true, false));
        var result = tree(call("list_reference_analyses", Map.of()));
        assertThat(result.at("/data/totalElements").asInt()).isEqualTo(41);
        assertThat(result.at("/data/nextPage").asInt()).isEqualTo(1);
        verify(analyses).history(owner, 0, 20, null, "CREATED_AT_DESC", null, null);
        when(ideations.listOwned(owner, 20, 0)).thenReturn(new ReferenceIdeationHistoryResponse(
                ReferenceIdeationHistoryResponse.SCHEMA_VERSION, List.of(), 20, 0, true));
        assertThat(tree(call("list_reference_ideations", Map.of())).at("/data/nextOffset").asInt()).isEqualTo(20);
        verify(ideations).listOwned(owner, 20, 0);
    }

    @Test
    void listAcceptsEachPlatformAndCombinesFiltersBeforePagination() {
        for (var platform : ProjectHistoryPlatform.values()) {
            when(analyses.history(owner, 1, 2, ReferenceAnalysisStatus.COMPLETED, "CREATED_AT_ASC", id, platform))
                    .thenReturn(new ReferenceAnalysisHistoryPageResponse(List.of(), 1, 2, 5, 3, true, true));
            var arguments = Map.<String, Object>of("platform", platform.name(), "status", "COMPLETED",
                    "categoryId", id.toString(), "sort", "CREATED_AT_ASC", "page", 1, "pageSize", 2);
            assertThat(new DefaultJsonSchemaValidator(mapper).validate(tools.getFirst().tool().inputSchema(), arguments).valid()).isTrue();
            var result = tree(call("list_reference_analyses", arguments));
            assertThat(result.at("/data/totalElements").asInt()).isEqualTo(5);
            assertThat(result.at("/data/nextPage").asInt()).isEqualTo(2);
            verify(analyses).history(owner, 1, 2, ReferenceAnalysisStatus.COMPLETED, "CREATED_AT_ASC", id, platform);
        }
    }

    @Test
    void omittedArgumentsUseListDefaults() {
        when(analyses.history(owner, 0, 20, null, "CREATED_AT_DESC", null, null))
                .thenReturn(new ReferenceAnalysisHistoryPageResponse(List.of(), 0, 20, 0, 0, false, false));
        when(ideations.listOwned(owner, 20, 0)).thenReturn(new ReferenceIdeationHistoryResponse(
                ReferenceIdeationHistoryResponse.SCHEMA_VERSION, List.of(), 20, 0, false));
        assertThat(call("list_reference_analyses", null).isError()).isFalse();
        assertThat(call("list_reference_ideations", null).isError()).isFalse();
        verify(analyses).history(owner, 0, 20, null, "CREATED_AT_DESC", null, null);
        verify(ideations).listOwned(owner, 20, 0);
    }

    @Test
    void largestPageKeepsJpaOffsetWithinIntRange() {
        int page = Integer.MAX_VALUE / 20;
        when(analyses.history(owner, page, 20, null, "CREATED_AT_DESC", null, null))
                .thenReturn(new ReferenceAnalysisHistoryPageResponse(List.of(), page, 20, 0, 0, false, true));
        assertThat(new DefaultJsonSchemaValidator(mapper).validate(tools.getFirst().tool().inputSchema(), Map.of("page", page)).valid())
                .isTrue();
        assertThat(call("list_reference_analyses", Map.of("page", page)).isError()).isFalse();
        verify(analyses).history(owner, page, 20, null, "CREATED_AT_DESC", null, null);
    }

    @Test
    void selectedAnalysisSectionUsesPublicDtoAndExcludesNestedPrivateKeys() throws Exception {
        var result = analysisResult();
        ((Map<String, Object>) result.get("videoSummary")).put("systemPrompt", "secret");
        when(analyses.getIndividual(owner, id)).thenReturn(analysis(ReferenceAnalysisStatus.COMPLETED, null, result));
        var response = call("get_reference_analysis", Map.of("analysisId", id.toString(), "sections", List.of("videoSummary")));
        var body = tree(response);
        assertThat(body.at("/data/result/schemaVersion").asText()).isEqualTo("reference_analysis.v3");
        assertThat(body.at("/data/result/videoSummary/content").asText()).isEqualTo("요약");
        assertThat(body.at("/data/result").has("scenes")).isFalse();
        assertThat(body.at("/partial").asBoolean()).isTrue();
        assertThat(mapper.writeValueAsString(response)).doesNotContain("systemPrompt", "secret");
        assertThat(((McpSchema.TextContent) response.content().getFirst()).text()).isEqualTo(mapper.writeValueAsString(response.structuredContent()));
    }

    @Test
    void unrequestedMalformedSectionDoesNotBreakSelectedPublicSection() throws Exception {
        var result = analysisResult();
        result.put("videoSummary", Map.of("content", Map.of("secret", "internal")));
        when(analyses.getIndividual(owner, id)).thenReturn(analysis(ReferenceAnalysisStatus.COMPLETED, null, result));
        assertThat(call("get_reference_analysis", Map.of("analysisId", id.toString(), "sections", List.of("scenes"))).isError()).isFalse();
        assertThat(error(call("get_reference_analysis", Map.of("analysisId", id.toString())))).isEqualTo("RESULT_UNAVAILABLE");
    }

    @Test
    void ideationUsesPublicFixtureKeepsSourceAndAvailabilityMetadataAndProjectsAllIdeaTypes() throws Exception {
        var fixture = ideationFixture();
        when(ideations.getOwned(owner, id)).thenReturn(fixture);
        var response = tree(call("get_reference_ideation", Map.of("ideationId", id.toString())));
        assertThat(response.at("/data/result")).isEqualTo(mapper.valueToTree(fixture.result()));
        assertThat(response.at("/data/sources")).isEqualTo(mapper.valueToTree(fixture.sources()));
        assertThat(response.at("/data/promptAvailable").asBoolean()).isFalse();
        when(ideations.listOwned(owner, 20, 0)).thenReturn(new ReferenceIdeationHistoryResponse(
                ReferenceIdeationHistoryResponse.SCHEMA_VERSION, List.of(fixture), 20, 0, true));
        var list = tree(call("list_reference_ideations", Map.of()));
        assertThat(list.at("/data/items/0").has("result")).isFalse();
        assertThat(list.path("partial").asBoolean()).isTrue();
        assertThat(list.path("omittedSections").toString()).contains("ideas");
        verify(ideations).getOwned(owner, id);
        verify(ideations).listOwned(owner, 20, 0);
        verifyNoInteractions(analyses);
    }

    @Test
    void nestedIdeationPrivateFieldsAreExcludedAndMalformedLegacyResultIsExplicit() throws Exception {
        var fixture = ideationFixture();
        var ideas = (List<Map<String, Object>>) fixture.result().get("ideas");
        ideas.get(0).put("systemPrompt", "secret");
        ((Map<String, Object>) ideas.get(2).get("sourceApplications")).put("privateMedia", "secret");
        when(ideations.getOwned(owner, id)).thenReturn(fixture);
        assertThat(mapper.writeValueAsString(call("get_reference_ideation", Map.of("ideationId", id.toString()))))
                .doesNotContain("systemPrompt", "privateMedia", "secret");
        ideas.get(0).put("title", Map.of("privateMedia", "secret"));
        assertThat(error(call("get_reference_ideation", Map.of("ideationId", id.toString())))).isEqualTo("RESULT_UNAVAILABLE");
        when(ideations.getOwned(owner, id)).thenThrow(new BusinessException(ErrorCode.REFERENCE_IDEATION_NOT_FOUND, "secret"));
        assertThat(error(call("get_reference_ideation", Map.of("ideationId", id.toString()))))
                .isEqualTo(ErrorCode.REFERENCE_IDEATION_NOT_FOUND.getCode());
    }

    @Test
    void failedExpiredAndUnsupportedResponsesKeepFailureAndDoNotExposeUnexpectedResult() {
        var failure = new ReferenceAnalysisFailureResponse("SOURCE_UNAVAILABLE", "원본 영상을 준비할 수 없습니다.", false);
        for (var status : List.of(ReferenceAnalysisStatus.FAILED, ReferenceAnalysisStatus.EXPIRED, ReferenceAnalysisStatus.QUEUED)) {
            when(analyses.getIndividual(owner, id)).thenReturn(analysis(status, failure, Map.of("internal", "secret")));
            var response = tree(call("get_reference_analysis", Map.of("analysisId", id.toString())));
            assertThat(response.at("/data/status").asText()).isEqualTo(status.name());
            assertThat(response.at("/data/failure/code").asText()).isEqualTo("SOURCE_UNAVAILABLE");
            assertThat(response.at("/data/failure/retryable").asBoolean()).isFalse();
            assertThat(response.at("/data/result").isNull()).isTrue();
        }
        var unsupported = new ReferenceAnalysisFailureResponse(ReferenceAnalysisResponse.VERSION_UNSUPPORTED_CODE,
                "Reference analysis V3 결과를 사용할 수 없습니다.", false);
        when(analyses.getIndividual(owner, id)).thenReturn(analysis(ReferenceAnalysisStatus.FAILED, unsupported, null));
        assertThat(tree(call("get_reference_analysis", Map.of("analysisId", id.toString())))
                .at("/data/failure/code").asText()).isEqualTo(ReferenceAnalysisResponse.VERSION_UNSUPPORTED_CODE);
        when(analyses.getIndividual(owner, id)).thenReturn(analysis(ReferenceAnalysisStatus.COMPLETED, null,
                Map.of("schemaVersion", "reference_analysis.v2")));
        assertThat(error(call("get_reference_analysis", Map.of("analysisId", id.toString())))).isEqualTo("RESULT_UNAVAILABLE");
    }

    @Test
    void businessAndUnexpectedErrorsNeverExposeExceptionMessages() {
        when(analyses.getIndividual(owner, id)).thenThrow(new BusinessException(ErrorCode.NOT_FOUND, "sql secret"));
        var notFound = call("get_reference_analysis", Map.of("analysisId", id.toString()));
        assertThat(error(notFound)).isEqualTo(ErrorCode.NOT_FOUND.getCode());
        assertThat(tree(notFound).path("message").asText()).isEqualTo(ErrorCode.NOT_FOUND.getMessage());
        doThrow(new IllegalStateException("sql secret")).when(analyses).getIndividual(owner, id);
        assertThat(error(call("get_reference_analysis", Map.of("analysisId", id.toString())))).isEqualTo("INTERNAL");
    }

    @Test
    void oversizedUnicodeAndEscapedContentHasHonestOmissionsAndBothPayloadCaps() throws Exception {
        var result = analysisResult();
        ((Map<String, Object>) result.get("videoSummary")).put("content", "한글\"\\\n".repeat(10000));
        when(analyses.getIndividual(owner, id)).thenReturn(analysis(ReferenceAnalysisStatus.COMPLETED, null, result));
        var response = call("get_reference_analysis", Map.of("analysisId", id.toString()));
        var body = tree(response);
        assertThat(body.path("partial").asBoolean()).isTrue();
        assertThat(body.path("truncatedPaths").toString()).contains("result.videoSummary");
        assertThat(body.path("nextRetrieval").asText()).contains("sections", "웹");
        assertThat(mapper.writeValueAsBytes(response.structuredContent()).length).isLessThanOrEqualTo(24 * 1024);
        assertThat(mapper.writeValueAsBytes(response).length).isLessThanOrEqualTo(64 * 1024);
    }

    @Test
    void fullCallToolResultEscapingCapAppliesEvenBelowStructuredCap() throws Exception {
        var result = analysisResult();
        ((Map<String, Object>) result.get("videoSummary")).put("content", "\"".repeat(11200));
        when(analyses.getIndividual(owner, id)).thenReturn(analysis(ReferenceAnalysisStatus.COMPLETED, null, result));
        var response = call("get_reference_analysis", Map.of("analysisId", id.toString(), "sections", List.of("videoSummary")));
        assertThat(tree(response).path("truncatedPaths").toString()).contains("result.videoSummary");
        assertThat(mapper.writeValueAsBytes(response.structuredContent()).length).isLessThanOrEqualTo(24 * 1024);
        assertThat(mapper.writeValueAsBytes(response).length).isLessThanOrEqualTo(64 * 1024);
    }

    @Test
    void oversizedMetadataReturnsExplicitBoundedError() {
        var item = new ReferenceAnalysisHistoryItemResponse(id, UUID.randomUUID(), "가".repeat(30000),
                "YOUTUBE", "v", ReferenceAnalysisStatus.COMPLETED, null, null, List.of());
        when(analyses.history(owner, 0, 20, null, "CREATED_AT_DESC", null, null)).thenReturn(
                new ReferenceAnalysisHistoryPageResponse(List.of(item), 0, 20, 1, 1, false, false));
        assertThat(error(call("list_reference_analyses", Map.of()))).isEqualTo("RESPONSE_TOO_LARGE");
    }

    @Test
    void metricSortEnumsAdvertiseAndDelegateAllSharedServiceFilters() {
        for (var sort : ReferenceAnalysisTools.Sort.values()) {
            when(analyses.history(owner, 1, 2, ReferenceAnalysisStatus.COMPLETED, sort.name(), id, ProjectHistoryPlatform.TIKTOK))
                    .thenReturn(new ReferenceAnalysisHistoryPageResponse(List.of(), 1, 2, 0, 0, false, false));
            var args = Map.<String, Object>of("sort", sort.name(), "page", 1, "pageSize", 2,
                    "status", "COMPLETED", "categoryId", id.toString(), "platform", "TIKTOK");
            assertThat(new DefaultJsonSchemaValidator(mapper).validate(tools.getFirst().tool().inputSchema(), args).valid()).isTrue();
            assertThat(call("list_reference_analyses", args).isError()).isFalse();
            verify(analyses).history(owner, 1, 2, ReferenceAnalysisStatus.COMPLETED, sort.name(), id, ProjectHistoryPlatform.TIKTOK);
        }
    }

    @Test
    void metadataSelectionIsClosedUniqueAndAllowsMetadataOnlyAnalysisSections() throws Exception {
        for (Object selection : List.of(List.of(), List.of("unknown"), List.of("comments", "comments"), List.of(0))) {
            var args = Map.<String, Object>of("analysisId", id.toString(), "sourceMetadataSections", selection);
            assertThat(new DefaultJsonSchemaValidator(mapper).validate(tools.get(1).tool().inputSchema(), args).valid()).isFalse();
            assertThat(error(call("get_reference_analysis", args))).isEqualTo(ErrorCode.INVALID_INPUT_VALUE.getCode());
        }
        verifyNoInteractions(analyses);
        when(analyses.getIndividual(owner, id)).thenReturn(analysisWithMetadata(metadata()));
        var args = Map.<String, Object>of("analysisId", id.toString(), "sections", List.of(),
                "sourceMetadataSections", List.of("comments", "caption"));
        assertThat(new DefaultJsonSchemaValidator(mapper).validate(tools.get(1).tool().inputSchema(), args).valid()).isTrue();
        var body = tree(call("get_reference_analysis", args));
        assertThat(body.at("/data/result").size()).isEqualTo(1);
        assertThat(body.at("/data/sourceMetadata/caption").asText()).isEqualTo("원본 캡션");
        assertThat(body.at("/data/sourceMetadata/comments/selection").asText()).isEqualTo("LATEST");
        assertThat(body.at("/data/sourceMetadata/comments/items/0/text").asText()).isEqualTo("댓글");
        assertThat(body.at("/data/sourceMetadata").has("viewCount")).isFalse();
        assertThat(body.at("/data/sourceMetadata/publishedAt").asText()).isEqualTo("2026-10-01T00:00:00Z");
    }

    @Test
    void defaultDetailMetadataIsCompactSnapshotAndOldResponseKeepsMetadataAbsent() throws Exception {
        when(analyses.getIndividual(owner, id)).thenReturn(analysisWithMetadata(metadata()));
        var body = tree(call("get_reference_analysis", Map.of("analysisId", id.toString())));
        var snapshot = body.at("/data/sourceMetadata");
        assertThat(snapshot.path("viewCount").longValue()).isZero();
        assertThat(snapshot.has("shareCount")).isFalse();
        assertThat(snapshot.path("collectedAt").asText()).isEqualTo("2026-10-26T00:00:00Z");
        assertThat(snapshot.has("caption")).isFalse();
        assertThat(snapshot.has("comments")).isFalse();
        assertThat(body.path("omittedSections").toString()).contains("sourceMetadata.caption", "sourceMetadata.comments");
        when(analyses.getIndividual(owner, id)).thenReturn(analysis(ReferenceAnalysisStatus.COMPLETED, null, analysisResult()));
        assertThat(tree(call("get_reference_analysis", Map.of("analysisId", id.toString()))).at("/data").has("sourceMetadata")).isFalse();
    }

    @Test
    void metadataOnlyDetailKeepsSourceTextDurationAndCollectedMetricsTogether() throws Exception {
        var snapshot = metadata();
        String caption = "원본 캡션\n#태그";
        String sourceTitle = "피식대학 참교육하는 오스틴";
        String description = "#shorts #피식대학 #메코클 #오스틴";
        snapshot.put("title", sourceTitle);
        snapshot.put("caption", caption);
        snapshot.put("description", description);
        snapshot.put("commentCount", 0L);
        when(analyses.getIndividual(owner, id)).thenReturn(analysisWithMetadata(snapshot));

        // UI와 같은 저장 필드를 조회한다. 원문 선택이 최상위 길이나 실제 0을 누락시키면 안 된다.
        var response = call("get_reference_analysis", Map.of("analysisId", id.toString(),
                "sections", List.of(), "sourceMetadataSections", List.of("metrics", "title", "caption", "description")));
        assertThat(response.isError()).isFalse();
        var body = tree(response);
        assertThat(body.at("/data/durationSec").decimalValue()).isEqualByComparingTo("84.5");
        var actual = body.at("/data/sourceMetadata");
        // 사용자 편집용 제목과 수집한 원본 제목은 서로 대체하지 않는다.
        assertThat(body.at("/data/title").asText()).isEqualTo("제목");
        assertThat(actual.path("title").asText()).isEqualTo(sourceTitle);
        assertThat(actual.path("caption").asText()).isEqualTo(caption);
        assertThat(actual.path("description").asText()).isEqualTo(description);
        assertThat(actual.path("collectedAt").asText()).isEqualTo("2026-10-26T00:00:00Z");
        assertThat(actual.path("viewCount").isNumber()).isTrue();
        assertThat(actual.path("viewCount").longValue()).isZero();
        assertThat(actual.path("likeCount").longValue()).isEqualTo(7L);
        assertThat(actual.path("commentCount").isNumber()).isTrue();
        assertThat(actual.path("commentCount").longValue()).isZero();
        assertThat(actual.has("shareCount")).isFalse();
        assertThat(actual.has("comments")).isFalse();
        assertThat(body.at("/data/result").fieldNames()).toIterable().containsExactly("schemaVersion");
        assertThat(body.path("truncatedPaths").isEmpty()).isTrue();
    }

    @Test
    void listMetadataIsPublicSummaryWithZeroAndNoSourceText() throws Exception {
        var values = new LinkedHashMap<String, Object>();
        values.put("referenceAnalysisId", id);
        values.put("platform", "YOUTUBE");
        values.put("status", "COMPLETED");
        values.put("categoryIds", List.of());
        var summary = new LinkedHashMap<>(metadata());
        for (String field : List.of("caption", "comments", "publishedAt")) summary.remove(field);
        values.put("sourceMetadata", summary);
        var item = mapper.convertValue(values, ReferenceAnalysisHistoryItemResponse.class);
        when(analyses.history(owner, 0, 20, null, "CREATED_AT_DESC", null, null)).thenReturn(
                new ReferenceAnalysisHistoryPageResponse(List.of(item), 0, 20, 1, 1, false, false));
        var snapshot = tree(call("list_reference_analyses", Map.of())).at("/data/items/0/sourceMetadata");
        assertThat(snapshot.path("viewCount").longValue()).isZero();
        assertThat(snapshot.has("shareCount")).isFalse();
        assertThat(snapshot.has("caption")).isFalse();
        assertThat(snapshot.has("comments")).isFalse();
    }

    @Test
    void oversizedSelectedMetadataIsOmittedWholeWithoutLosingChosenAnalysis() throws Exception {
        var snapshot = metadata();
        snapshot.put("caption", "한글\"\\\n".repeat(3000));
        snapshot.put("comments", Map.of("selection", "LATEST", "limit", 10, "returnedCount", 10,
                "items", java.util.stream.IntStream.range(0, 10).mapToObj(i -> Map.of("text", "한글\"\\\n".repeat(350))).toList()));
        when(analyses.getIndividual(owner, id)).thenReturn(analysisWithMetadata(snapshot));
        var response = call("get_reference_analysis", Map.of("analysisId", id.toString(), "sections", List.of("videoSummary"),
                "sourceMetadataSections", List.of("metrics", "caption", "comments")));
        assertThat(response.isError()).isFalse();
        var body = tree(response);
        assertThat(body.at("/data/result/videoSummary/content").asText()).isEqualTo("요약");
        assertThat(body.at("/data/sourceMetadata/viewCount").longValue()).isZero();
        assertThat(body.at("/data/sourceMetadata").has("caption")).isFalse();
        assertThat(body.at("/data/sourceMetadata").has("comments")).isFalse();
        assertThat(body.path("truncatedPaths").toString()).contains("sourceMetadata.caption", "sourceMetadata.comments");
        assertThat(body.path("omittedSections").toString()).contains("sourceMetadata.caption", "sourceMetadata.comments");
        assertThat(body.path("partial").asBoolean()).isTrue();
        assertThat(body.path("nextRetrieval").asText()).contains("sourceMetadataSections", "웹");
        assertThat(mapper.writeValueAsBytes(response.structuredContent()).length).isLessThanOrEqualTo(24 * 1024);
        assertThat(mapper.writeValueAsBytes(response).length).isLessThanOrEqualTo(64 * 1024);
        // Unselected large metadata must not bypass projection through the DTO envelope.
        var compact = call("get_reference_analysis", Map.of("analysisId", id.toString(), "sections", List.of("videoSummary")));
        assertThat(compact.isError()).isFalse();
        assertThat(tree(compact).at("/data/sourceMetadata").has("comments")).isFalse();
        assertThat(tree(compact).path("truncatedPaths").isEmpty()).isTrue();
    }

    @Test
    void nearBudgetAnalysisAndMetadataMarkersAlwaysProduceBoundedEnvelope() throws Exception {
        for (int length : List.of(22000, 23000, 24000, 24500)) {
            var result = analysisResult();
            ((Map<String, Object>) result.get("videoSummary")).put("content", "x".repeat(length));
            var snapshot = metadata();
            snapshot.put("caption", "가".repeat(15000));
            when(analyses.getIndividual(owner, id)).thenReturn(analysisWithMetadata(snapshot, result));
            var response = call("get_reference_analysis", Map.of("analysisId", id.toString(),
                    "sections", List.of("videoSummary"), "sourceMetadataSections", List.of("caption")));
            assertThat(response.isError()).as("content length %s", length).isFalse();
            assertThat(tree(response).path("truncatedPaths").toString()).contains("sourceMetadata.caption");
            if (length == 22000) assertThat(tree(response).at("/data/result/videoSummary/content").asText()).hasSize(length);
            assertThat(mapper.writeValueAsBytes(response.structuredContent()).length).isLessThanOrEqualTo(24 * 1024);
            assertThat(mapper.writeValueAsBytes(response).length).isLessThanOrEqualTo(64 * 1024);
        }
    }

    @Test
    void collectedEmptyCommentsAndProviderTruncationRemainVisibleOnlyWhenSelected() throws Exception {
        var snapshot = metadata();
        snapshot.put("comments", Map.of("selection", "LATEST", "limit", 10, "returnedCount", 0, "items", List.of()));
        snapshot.put("truncatedFields", List.of("caption"));
        when(analyses.getIndividual(owner, id)).thenReturn(analysisWithMetadata(snapshot));
        var selected = tree(call("get_reference_analysis", Map.of("analysisId", id.toString(), "sections", List.of(),
                "sourceMetadataSections", List.of("caption", "comments"))));
        assertThat(selected.at("/data/sourceMetadata/comments/returnedCount").intValue()).isZero();
        assertThat(selected.at("/data/sourceMetadata/comments/items").isEmpty()).isTrue();
        assertThat(selected.at("/data/sourceMetadata/truncatedFields").toString()).contains("caption");
        var defaults = tree(call("get_reference_analysis", Map.of("analysisId", id.toString())));
        assertThat(defaults.at("/data/sourceMetadata").has("truncatedFields")).isFalse();
    }

    private Map<String, Object> metadata() {
        return new LinkedHashMap<>(Map.of("schemaVersion", "reference-source-metadata.v1",
                "collectedAt", "2026-10-26T00:00:00Z", "viewCount", 0L, "likeCount", 7L,
                "viewCountSource", "statistics.viewCount", "publishedAt", "2026-10-01T00:00:00Z", "caption", "원본 캡션",
                "comments", Map.of("selection", "LATEST", "limit", 10, "returnedCount", 1,
                        "items", List.of(Map.of("text", "댓글", "likeCount", 0L)))));
    }

    private ReferenceAnalysisResponse analysisWithMetadata(Map<String, Object> metadata) throws Exception {
        return analysisWithMetadata(metadata, analysisResult());
    }

    private ReferenceAnalysisResponse analysisWithMetadata(Map<String, Object> metadata, Map<String, Object> result) {
        var response = mapper.convertValue(analysis(ReferenceAnalysisStatus.COMPLETED, null, result),
                new com.fasterxml.jackson.core.type.TypeReference<LinkedHashMap<String, Object>>() {});
        response.put("sourceMetadata", ReferenceSourceMetadataResponse.from(metadata));
        return mapper.convertValue(response, ReferenceAnalysisResponse.class);
    }

    private McpSchema.CallToolResult call(String name, Map<String, Object> args) {
        return tools.stream().filter(tool -> tool.tool().name().equals(name)).findFirst().orElseThrow()
                .callHandler().apply(context, new McpSchema.CallToolRequest(name, args));
    }

    private JsonNode tree(McpSchema.CallToolResult result) { return mapper.valueToTree(result.structuredContent()); }
    private String error(McpSchema.CallToolResult result) {
        assertThat(result.isError()).isTrue();
        assertThat(tree(result).path("retryable").asBoolean()).isFalse();
        return tree(result).path("code").asText();
    }

    private Map<String, Object> analysisResult() throws Exception {
        try (var stream = getClass().getClassLoader().getResourceAsStream(
                "contracts/reference-analysis-common-insights-v3/individual-v3-bundle-r1/fixtures/individual-v3-valid.json")) {
            return mapper.readValue(stream, new com.fasterxml.jackson.core.type.TypeReference<LinkedHashMap<String, Object>>() {});
        }
    }

    private ReferenceIdeationResponse ideationFixture() throws Exception {
        try (var stream = getClass().getClassLoader().getResourceAsStream(
                "contracts/reference-ideation-public-v1/fixtures/response-completed.json")) {
            return mapper.readValue(stream, ReferenceIdeationResponse.class);
        }
    }

    private ReferenceAnalysisResponse analysis(ReferenceAnalysisStatus status, ReferenceAnalysisFailureResponse failure, Map<String, Object> result) {
        return new ReferenceAnalysisResponse(ReferenceAnalysisResponse.SCHEMA_VERSION, id, UUID.randomUUID(),
                "https://example.com", "YOUTUBE", "video", new BigDecimal("84.5"), "제목", "메모", status,
                failure, result, null, null, false, false);
    }
}
