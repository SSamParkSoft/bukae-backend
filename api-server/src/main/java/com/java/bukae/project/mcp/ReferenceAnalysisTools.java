package com.java.bukae.project.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.victools.jsonschema.generator.SchemaGenerator;
import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import com.java.bukae.project.dto.ProjectHistoryPlatform;
import com.java.bukae.project.service.ReferenceIntelligenceService;
import io.modelcontextprotocol.server.McpStatelessServerFeatures.SyncToolSpecification;
import jakarta.validation.Validator;
import jakarta.validation.constraints.*;

import java.util.*;

/** 기존 소유자 조회 서비스와 공개 DTO를 사용하는 MCP 읽기 어댑터. */
public final class ReferenceAnalysisTools {
    private final ReferenceIntelligenceService service;
    private final McpReadToolSupport support;

    public ReferenceAnalysisTools(ReferenceIntelligenceService service, ObjectMapper mapper,
                                  SchemaGenerator generator, Validator validator, McpReadLimits limits) {
        this.service = service;
        this.support = new McpReadToolSupport(mapper, generator, validator, limits);
    }

    public List<SyncToolSpecification> specifications() {
        return List.of(support.specification("list_reference_analyses",
                        "본인 분석 목록. platform 생략 시 전체, 지정 시 INSTAGRAM/YOUTUBE/TIKTOK 중 하나. page 기본 0, pageSize 기본 20(1~20). 결과/URL은 get_reference_analysis로 조회합니다.",
                        ListInput.class, this::list),
                support.specification("get_reference_analysis",
                        "본인 분석의 공개 상태/실패/결과. sections 생략 시 모든 공개 section. 프롬프트/PDF는 제공하지 않습니다. 크기 초과 section은 명시하며 단독 sections 또는 부캐 웹에서 확인합니다.",
                        GetInput.class, this::get));
    }

    public enum Section { videoSummary, transcriptSegments, scenes, frameworkStages }
    public enum Sort { CREATED_AT_DESC, CREATED_AT_ASC }
    // JPA의 firstResult는 int다. 모든 허용 pageSize에서 page*size가 범위를 넘지 않아야 한다.
    public record ListInput(@Min(0) @Max(Integer.MAX_VALUE / 20) Integer page,
                            @Min(1) @Max(20) Integer pageSize, ReferenceAnalysisStatus status,
                            @Pattern(regexp = McpReadToolSupport.UUID_PATTERN) String categoryId, Sort sort, ProjectHistoryPlatform platform) { }
    public record GetInput(@NotNull @Pattern(regexp = McpReadToolSupport.UUID_PATTERN) String analysisId,
                           @Size(min = 1, max = 4) List<@NotNull Section> sections) { }

    private Map<String, Object> list(UUID owner, ListInput input) {
        int page = input.page() == null ? 0 : input.page();
        int size = input.pageSize() == null ? 20 : input.pageSize();
        var response = service.history(owner, page, size, input.status(),
                input.sort() == null ? Sort.CREATED_AT_DESC.name() : input.sort().name(),
                input.categoryId() == null ? null : UUID.fromString(input.categoryId()), input.platform());
        var data = support.publicMetadata(response);
        data.put("nextPage", response.hasNext() ? page + 1 : null);
        return support.list(data, false, List.of(),
                "다음 목록은 list_reference_analyses의 page=nextPage. 상세/URL은 get_reference_analysis(analysisId=referenceAnalysisId).");
    }

    private Map<String, Object> get(UUID owner, GetInput input) {
        var selected = McpReadToolSupport.sections(input.sections(), Section.values());
        var response = service.getIndividual(owner, UUID.fromString(input.analysisId()));
        var result = response.status() == ReferenceAnalysisStatus.COMPLETED ? publicResult(response.result(), selected) : null;
        return support.detail(support.publicMetadata(response), result, selected,
                Arrays.stream(Section.values()).map(Enum::name).toList(),
                "누락된 section은 get_reference_analysis에서 같은 analysisId와 sections=[section]로 조회합니다. 단일 section도 제한을 넘으면 부캐 웹 상세에서 확인하세요.");
    }

    private Map<String, Object> publicResult(Map<String, Object> raw, List<String> selected) {
        if (raw == null || !"reference_analysis.v3".equals(raw.get("schemaVersion"))) {
            throw new McpReadToolSupport.PublicResultUnavailable();
        }
        // 서비스의 canonical 검증은 유지한다. 여기서는 동적 Map의 공개 응답 subset만 구성해
        // summary/transcript 등에 저장된 비공개 확장 키가 새 전송으로 유출되지 않게 한다.
        var result = new LinkedHashMap<String, Object>();
        result.put("schemaVersion", raw.get("schemaVersion"));
        for (String section : selected) {
            result.put(section, switch (Section.valueOf(section)) {
                case videoSummary -> support.object(raw.get(section), "content,flow", "", "threeLineSummary");
                case transcriptSegments -> support.objects(raw.get(section), value ->
                        support.object(value, "id,text", "startSec,endSec", ""));
                case scenes -> support.objects(raw.get(section), value -> support.object(value,
                        "id,subject,action,camera,framing,composition,visibleContent,narrativeFunction",
                        "startSec,endSec", "captionSignals,audioSignals"));
                case frameworkStages -> support.objects(raw.get(section), value -> {
                    var stage = support.object(value, "id,name,role,contentSummary,integratedInterpretation", "startSec,endSec",
                            "transcriptSegmentIds,sceneIds");
                    stage.put("videoEvidence", support.objects(((Map<?, ?>) value).get("videoEvidence"), evidence ->
                            support.object(evidence, "referenceAnalysisId,frameworkStageId,observation", "startSec,endSec", "")));
                    return stage;
                });
            });
        }
        return result;
    }
}
