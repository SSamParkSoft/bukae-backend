package com.java.bukae.project.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.victools.jsonschema.generator.SchemaGenerator;
import com.java.bukae.project.admission.PublicAdmissionBusyException;
import com.java.bukae.project.admission.PublicAdmissionCoordinator;
import com.java.bukae.project.dto.request.CreateReferenceAnalysisRequest;
import com.java.bukae.project.service.ReferenceIntelligenceService;
import com.java.bukae.security.mcp.McpRequestPrincipal;
import com.java.bukae.security.mcp.McpScopePolicy;
import io.modelcontextprotocol.server.McpStatelessServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.spec.McpSchema;
import jakarta.validation.Valid;
import jakarta.validation.Validator;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

/** HTTP와 같은 coordinator/service로 단일 URL을 접수한다. 분석 완료는 기다리지 않는다. */
public final class ReferenceAnalysisCreateTools {
    private static final String OPERATION = "REFERENCE_ANALYSIS";
    private final PublicAdmissionCoordinator coordinator;
    private final ReferenceIntelligenceService service;
    private final McpToolSupport support;

    public ReferenceAnalysisCreateTools(PublicAdmissionCoordinator coordinator, ReferenceIntelligenceService service,
                                       ObjectMapper mapper, SchemaGenerator generator, Validator validator) {
        this.coordinator = coordinator;
        this.service = service;
        this.support = new McpToolSupport(mapper, generator, validator);
    }

    public record CreateInput(@NotBlank @Size(max = 128) String requestKey,
                              @NotNull @Valid CreateReferenceAnalysisRequest request) { }

    public List<SyncToolSpecification> specifications() {
        return List.of(support.specification("create_reference_analysis",
                "사용자가 Instagram Reels, YouTube, TikTok 영상 URL로 새 분석을 원할 때 사용합니다. 특정 요청 문구는 필요 없습니다. 다른 의도 없이 영상 URL만 전달한 경우도 새 분석 요청으로 처리합니다. 기존 분석 여부·저장된 결과 조회를 요청하거나 분석하지 말라고 한 경우에는 생성하지 마세요. 영상 URL 한 개를 비동기로 접수하며 여러 URL은 URL마다 호출합니다. requestKey는 AI가 의도마다 생성하고 같은 요청 재시도 동안 유지하세요. 사용자가 별도 발급할 필요는 없습니다. request는 sourceUrl 필수, title/categoryIds/memo 선택 입력입니다. 응답 ID는 get_reference_analysis(analysisId=referenceAnalysisId)로 조회하세요. 이전 분석 완료나 조회를 기다리지 않고 다음 URL을 다른 requestKey로 접수할 수 있습니다. 자동 재접수나 완료 대기는 하지 않습니다. PLAN001 오류를 받으면 자동 재시도하지 말고 반환된 message와 action.url의 요금제 확인 링크를 사용자에게 안내하세요. 분석 진행 중에도 같은 오류가 발생할 수 있으므로 체험을 모두 사용했다고 단정하지 마세요.",
                CreateInput.class, McpScopePolicy.CREATE,
                McpSchema.ToolAnnotations.builder().readOnlyHint(false).destructiveHint(false)
                        .idempotentHint(true).openWorldHint(true).build(), this::create, failure -> {
                    if (failure instanceof PublicAdmissionBusyException) {
                        return Map.of("code", "BUSY", "message", "접수가 일시 지연되었습니다. 5초 후 같은 requestKey와 request로 다시 시도하세요.",
                                "retryable", true, "retryAfterSeconds", 5);
                    }
                    return McpToolSupport.error("INTERNAL", "분석 접수 요청을 처리하지 못했습니다.");
                }));
    }

    private Map<String, Object> create(McpRequestPrincipal principal, CreateInput input) {
        String key = admissionKey(principal, input.requestKey());
        // 어댑터에 트랜잭션을 열지 않는다. coordinator가 commit한 후에만 접수 ID를 공개한다.
        var response = coordinator.admit(principal.userId(), OPERATION, key, input.request(),
                () -> service.createIndividual(principal.userId(), input.request(), key));
        return Map.of("referenceAnalysisId", response.referenceAnalysisId(), "status", response.status(),
                "nextRetrieval", "필요할 때 get_reference_analysis(analysisId=" + response.referenceAnalysisId()
                        + ")로 상태/결과를 조회하세요. 다음 URL 접수는 기다릴 필요가 없습니다.");
    }

    static String admissionKey(McpRequestPrincipal principal, String requestKey) {
        // 토큰/authorizationId/JSON-RPC ID는 회전·재시도로 바뀐다. 영속 연결과 의도만 키에 포함한다.
        String identity = principal.userId() + "\n" + principal.connectionId() + "\n" + OPERATION + "\n" + requestKey;
        try {
            return "mcp:reference-analysis:" + HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(identity.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
