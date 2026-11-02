package com.java.bukae.project.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.victools.jsonschema.generator.SchemaGenerator;
import com.java.bukae.project.service.ReferencePlanningGuideService;
import io.modelcontextprotocol.server.McpStatelessServerFeatures.SyncToolSpecification;
import jakarta.validation.Validator;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.util.List;
import java.util.UUID;

/** 공통 기획 지침을 기존 조회 scope/한도/크기 경계로 전달한다. */
public final class ReferencePlanningTools {
    private final ReferencePlanningGuideService service;
    private final McpReadToolSupport support;

    public ReferencePlanningTools(ReferencePlanningGuideService service, ObjectMapper mapper,
            SchemaGenerator generator, Validator validator, McpReadLimits limits) {
        this.service = service;
        this.support = new McpReadToolSupport(mapper, generator, validator, limits);
    }

    public List<SyncToolSpecification> specifications() {
        return List.of(support.specification("get_reference_planning_guide",
                "사용자가 저장된 영상 분석을 참고해 자신의 영상 기획·대본을 만들고 싶어 하거나 기획 프롬프트/진행 지침을 요청할 때 사용합니다. 완료된 본인 분석의 기획 지침. 웹과 동일한 프롬프트 이용 권한이 필요합니다. 새 분석/기획/PDF 생성이나 사용 기록 없이 지침만 조회합니다. 실제 분석 자료는 get_reference_analysis의 videoSummary, transcriptSegments, scenes, frameworkStages로 별도 조회하세요. 누락·잘린 자료를 추측해 채우지 마세요.",
                Input.class, (owner, input) -> {
                    var guide = service.getGuide(owner, UUID.fromString(input.analysisId()));
                    var data = support.publicMetadata(guide);
                    data.put("referenceAnalysisId", input.analysisId());
                    // 지침은 불완전한 텍스트로 잘라 내지 않는다. 공통 envelope의 두 크기 한도를 모두 검사한다.
                    return support.list(data, false, List.of(),
                            "get_reference_analysis(analysisId=" + input.analysisId()
                                    + ", sections=[videoSummary,transcriptSegments,scenes,frameworkStages])로 공개 분석 자료를 조회하세요. partial/omittedSections/truncatedPaths를 확인하고 누락된 section은 단독 재조회하세요. 자료가 여전히 없으면 부족함을 알리고 내용을 지어내지 마세요.");
                }));
    }

    public record Input(@NotNull @Pattern(regexp = McpReadToolSupport.UUID_PATTERN) String analysisId) { }
}
