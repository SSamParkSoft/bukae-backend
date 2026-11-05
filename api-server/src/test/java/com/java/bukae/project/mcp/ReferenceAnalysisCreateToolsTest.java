package com.java.bukae.project.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.github.victools.jsonschema.generator.*;
import com.github.victools.jsonschema.module.jackson.JacksonModule;
import com.github.victools.jsonschema.module.jakarta.validation.JakartaValidationModule;
import com.github.victools.jsonschema.module.jakarta.validation.JakartaValidationOption;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.admission.*;
import com.java.bukae.project.dto.request.CreateReferenceAnalysisRequest;
import com.java.bukae.project.dto.response.ReferenceAnalysisResponse;
import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import com.java.bukae.project.service.ReferenceIntelligenceService;
import com.java.bukae.security.mcp.McpRequestPrincipal;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.server.McpStatelessServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.json.schema.jackson2.DefaultJsonSchemaValidator;
import jakarta.validation.Validation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.function.Supplier;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ReferenceAnalysisCreateToolsTest {
    private final ObjectMapper mapper = JsonMapper.builder().findAndAddModules().build();
    private final ReferenceIntelligenceService service = mock(ReferenceIntelligenceService.class);
    private final PublicAdmissionCoordinator coordinator = mock(PublicAdmissionCoordinator.class);
    private final UUID owner = UUID.randomUUID(), connection = UUID.randomUUID(), analysis = UUID.randomUUID();
    private SyncToolSpecification tool;

    @BeforeEach
    void setup() {
        var generator = new SchemaGenerator(new SchemaGeneratorConfigBuilder(mapper,
                SchemaVersion.DRAFT_2020_12, OptionPreset.PLAIN_JSON).with(new JacksonModule())
                .with(new JakartaValidationModule(JakartaValidationOption.NOT_NULLABLE_FIELD_IS_REQUIRED,
                        JakartaValidationOption.NOT_NULLABLE_METHOD_IS_REQUIRED))
                .with(Option.NULLABLE_FIELDS_BY_DEFAULT, Option.NULLABLE_ARRAY_ITEMS_ALLOWED).build());
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            tool = new ReferenceAnalysisCreateTools(coordinator, service, mapper, generator,
                    factory.getValidator()).specifications().getFirst();
        }
        when(coordinator.admit(any(), anyString(), anyString(), any(), any())).thenAnswer(invocation ->
                ((Supplier<?>) invocation.getArgument(4)).get());
        when(service.createIndividual(any(), any(), anyString())).thenReturn(new ReferenceAnalysisResponse(
                "reference-analysis-response.v3", analysis, null, null, null, null, null, null, null,
                ReferenceAnalysisStatus.QUEUED, null, Map.of("private", "must not escape"), null, null));
    }

    @Test
    void creationIsAnnotatedAndUsesCommittedAdmissionWithCompactResponse() throws Exception {
        assertThat(tool.tool().annotations().readOnlyHint()).isFalse();
        assertThat(tool.tool().annotations().destructiveHint()).isFalse();
        assertThat(tool.tool().annotations().idempotentHint()).isTrue();
        assertThat(tool.tool().annotations().openWorldHint()).isTrue();
        var result = call(input("stable"), connection, "grant", Set.of("reference:read", "reference:create"));
        assertThat(result.isError()).isFalse();
        var body = mapper.valueToTree(result.structuredContent());
        assertThat(body.size()).isEqualTo(3);
        assertThat(body.path("referenceAnalysisId").asText()).isEqualTo(analysis.toString());
        assertThat(body.path("status").asText()).isEqualTo("QUEUED");
        assertThat(body.path("nextRetrieval").asText()).contains("get_reference_analysis", "analysisId=" + analysis);
        verify(coordinator).admit(eq(owner), eq("REFERENCE_ANALYSIS"), anyString(),
                eq(new CreateReferenceAnalysisRequest("https://youtu.be/video", null, null, null)), any());
    }

    @Test
    void exhaustedBetaTrialIncludesPricingLinkInTextAndStructuredError() throws Exception {
        doThrow(new BusinessException(ErrorCode.BETA_TRIAL_EXHAUSTED, "private admission detail"))
                .when(service).createIndividual(any(), any(), anyString());

        var result = call(input("k"), connection, "g", Set.of("reference:read", "reference:create"));
        var body = mapper.valueToTree(result.structuredContent());
        assertThat(result.isError()).isTrue();
        assertThat(body.path("code").asText()).isEqualTo("PLAN001");
        assertThat(body.path("retryable").asBoolean()).isFalse();
        assertThat(body.path("message").asText()).contains(ErrorCode.BETA_TRIAL_EXHAUSTED.getMessage(),
                "요금제 확인", "https://bukae.co.kr/pricing");
        assertThat(body.path("action")).isEqualTo(mapper.valueToTree(Map.of(
                "label", "요금제 확인", "url", "https://bukae.co.kr/pricing")));
        assertThat(mapper.readTree(((McpSchema.TextContent) result.content().getFirst()).text())).isEqualTo(body);
        assertThat(result.toString()).doesNotContain("private admission detail");
        assertThat(tool.tool().description()).contains("PLAN001", "요금제 확인", "자동 재시도하지");
        verify(service).createIndividual(eq(owner), any(), anyString());
    }

    @Test
    void otherBusinessErrorsKeepExistingResponseWithoutPricingAction() {
        doThrow(new BusinessException(ErrorCode.PLAN_ACCESS_PENDING, "private admission detail"))
                .when(service).createIndividual(any(), any(), anyString());

        var result = call(input("k"), connection, "g", Set.of("reference:read", "reference:create"));
        assertThat(result.isError()).isTrue();
        assertThat(result.structuredContent()).isEqualTo(Map.of(
                "code", ErrorCode.PLAN_ACCESS_PENDING.getCode(),
                "message", ErrorCode.PLAN_ACCESS_PENDING.getMessage(), "retryable", false));
    }

    @Test
    void oldReadTokensAndMissingPrincipalCannotCreate() {
        assertThat(code(call(input("k"), connection, "g", Set.of("reference:read"))))
                .isEqualTo(ErrorCode.ACCESS_DENIED.getCode());
        var anonymous = tool.callHandler().apply(McpTransportContext.EMPTY,
                new McpSchema.CallToolRequest(tool.tool().name(), input("k")));
        assertThat(code(anonymous)).isEqualTo(ErrorCode.LOGIN_REQUIRED.getCode());
        verifyNoInteractions(coordinator, service);
    }

    @Test
    void nestedSchemaAndRuntimeRejectUnknownNullCoercionAndNonCanonicalUuid() {
        var validator = new DefaultJsonSchemaValidator(mapper);
        var invalid = new ArrayList<Map<String, Object>>();
        invalid.add(Map.of("requestKey", "k"));
        invalid.add(Map.of("requestKey", "k", "request", Map.of()));
        invalid.add(Map.of("requestKey", "k", "request", Map.of("sourceUrl", "url", "userId", owner.toString())));
        invalid.add(Map.of("requestKey", "k", "request", Map.of("sourceUrl", 123)));
        invalid.add(Map.of("requestKey", "k", "request", Map.of("sourceUrl", true)));
        invalid.add(Map.of("requestKey", "k", "request", Map.of("sourceUrl", "url", "title", 123)));
        invalid.add(Map.of("requestKey", "k", "request", Map.of("sourceUrl", "url", "categoryIds", "not-an-array")));
        invalid.add(Map.of("requestKey", "k", "request", Map.of("sourceUrl", "url", "categoryIds", List.of("1-1-1-1-1"))));
        var withNull = new LinkedHashMap<String, Object>();
        withNull.put("sourceUrl", "url"); withNull.put("memo", null);
        invalid.add(Map.of("requestKey", "k", "request", withNull));
        for (var body : invalid) {
            assertThat(validator.validate(tool.tool().inputSchema(), body).valid()).as(body.toString()).isFalse();
            assertThat(code(call(body, connection, "g", Set.of("reference:read", "reference:create"))))
                    .as(body.toString()).isEqualTo(ErrorCode.INVALID_INPUT_VALUE.getCode());
        }
        assertThat(validator.validate(tool.tool().inputSchema(), input("k")).valid()).isTrue();
        verifyNoInteractions(coordinator, service);
    }

    @Test
    void beanValidationRejectsBlankOrOversizedKeysAndNestedFieldsBeforeAdmission() {
        for (var body : List.of(input(" "), input("k".repeat(129)),
                Map.<String, Object>of("requestKey", "k", "request", Map.of("sourceUrl", " ")),
                Map.<String, Object>of("requestKey", "k", "request", Map.of("sourceUrl", "url", "title", "t".repeat(201))),
                Map.<String, Object>of("requestKey", "k", "request", Map.of("sourceUrl", "url", "memo", "m".repeat(1001))))) {
            assertThat(code(call(body, connection, "g", Set.of("reference:read", "reference:create"))))
                    .isEqualTo(ErrorCode.INVALID_INPUT_VALUE.getCode());
        }
        verifyNoInteractions(coordinator, service);
    }

    @Test
    void keySurvivesTokenRotationAndSeparatesConnectionUserAndIntent() {
        var principal = new McpRequestPrincipal(owner, "client", connection, "g", Set.of("reference:read", "reference:create"));
        var key = ReferenceAnalysisCreateTools.admissionKey(principal, "k");
        assertThat(key).startsWith("mcp:reference-analysis:").hasSizeLessThanOrEqualTo(128);
        assertThat(ReferenceAnalysisCreateTools.admissionKey(new McpRequestPrincipal(owner, "client", connection,
                "rotated", principal.scopes()), "k")).isEqualTo(key);
        assertThat(ReferenceAnalysisCreateTools.admissionKey(new McpRequestPrincipal(owner, "client", UUID.randomUUID(),
                "g", principal.scopes()), "k")).isNotEqualTo(key);
        assertThat(ReferenceAnalysisCreateTools.admissionKey(new McpRequestPrincipal(UUID.randomUUID(), "client", connection,
                "g", principal.scopes()), "k")).isNotEqualTo(key);
        assertThat(ReferenceAnalysisCreateTools.admissionKey(principal, "different")).isNotEqualTo(key);
    }

    @Test
    void tenIndependentPendingAnalysesDoNotAcquireReadLimitsOrWaitForResults() {
        for (int i = 0; i < 10; i++) {
            var body = Map.<String, Object>of("requestKey", "intent-" + i,
                    "request", Map.of("sourceUrl", "https://youtu.be/video-" + i));
            assertThat(call(body, connection, "g", Set.of("reference:read", "reference:create")).isError()).isFalse();
        }
        verify(service, times(10)).createIndividual(eq(owner), any(), anyString());
        verify(service, never()).getIndividual(any(), any());
    }

    @Test
    void busyIsRetryableWithBoundedSameKeyAdviceAndUnexpectedErrorsStayPrivate() {
        doThrow(new PublicAdmissionBusyException()).when(coordinator).admit(any(), anyString(), anyString(), any(), any());
        var busy = mapper.valueToTree(call(input("k"), connection, "g", Set.of("reference:read", "reference:create")).structuredContent());
        assertThat(busy.path("retryable").asBoolean()).isTrue();
        assertThat(busy.path("retryAfterSeconds").asInt()).isBetween(1, 30);
        assertThat(busy.path("message").asText()).contains("requestKey");
        doThrow(new IllegalStateException("private SQL provider")).when(coordinator).admit(any(), anyString(), anyString(), any(), any());
        var failure = call(input("k"), connection, "g", Set.of("reference:read", "reference:create"));
        assertThat(code(failure)).isEqualTo("INTERNAL");
        assertThat(failure.toString()).doesNotContain("private SQL provider");
    }

    private Map<String, Object> input(String key) { return Map.of("requestKey", key, "request", Map.of("sourceUrl", "https://youtu.be/video")); }
    private McpSchema.CallToolResult call(Map<String, Object> input, UUID connectionId, String grant, Set<String> scopes) {
        return tool.callHandler().apply(McpTransportContext.create(Map.of(McpRequestPrincipal.ATTRIBUTE,
                new McpRequestPrincipal(owner, "client", connectionId, grant, scopes))),
                new McpSchema.CallToolRequest(tool.tool().name(), input));
    }
    private String code(McpSchema.CallToolResult result) { return mapper.valueToTree(result.structuredContent()).path("code").asText(); }
}
