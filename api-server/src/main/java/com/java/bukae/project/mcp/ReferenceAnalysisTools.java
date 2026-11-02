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
                        "본인 분석 목록. platform 생략 시 전체, 지정 시 INSTAGRAM/YOUTUBE/TIKTOK 중 하나. page 기본 0, pageSize 기본 20(1~20). *_COUNT_DESC 정렬은 해당 수치가 있는 항목만 반환하며 0도 포함합니다. sourceMetadata는 수집 시점 수치 요약이며 실시간 값이 아닙니다. 결과/URL은 get_reference_analysis로 조회합니다.",
                        ListInput.class, this::list),
                support.specification("get_reference_analysis",
                        "본인 분석의 공개 상태/실패/결과. sections 생략 시 모든 공개 분석 section. sections=[]로 분석 결과 section을 생략할 수 있습니다. 영상 길이는 data.durationSec(초). sourceMetadataSections 생략 시 metrics만 반환하며 viewCount/likeCount/commentCount/shareCount/saveCount를 포함합니다. 원문은 Instagram/TikTok caption, YouTube title과 description을 명시 선택합니다. 원본 제목은 data.sourceMetadata.title이며 사용자 수정 가능한 data.title과 구분합니다. 예: sourceMetadataSections=[metrics,title,caption,description]. 수집 시각은 data.sourceMetadata.collectedAt이며 수치는 실시간 값이 아닙니다. 수집되지 않은 metadata 필드는 생략하고 실제 0은 유지합니다. comments 등도 명시 선택합니다. 기획 지침은 get_reference_planning_guide(analysisId)로 조회합니다. 분석 자료 videoSummary/transcriptSegments/scenes/frameworkStages를 함께 조회하고 누락된 자료를 지어내지 마세요. PDF는 제공하지 않습니다. 크기 초과 section은 명시하며 단독 sections 또는 부캐 웹에서 확인합니다.",
                        GetInput.class, this::get));
    }

    public enum Section { videoSummary, transcriptSegments, scenes, frameworkStages }
    public enum Sort { CREATED_AT_DESC, CREATED_AT_ASC, VIEW_COUNT_DESC, LIKE_COUNT_DESC,
        COMMENT_COUNT_DESC, SHARE_COUNT_DESC, SAVE_COUNT_DESC }
    public enum SourceMetadataSection { metrics, title, caption, description, author, hashtags, comments }
    // JPA의 firstResult는 int다. 모든 허용 pageSize에서 page*size가 범위를 넘지 않아야 한다.
    public record ListInput(@Min(0) @Max(Integer.MAX_VALUE / 20) Integer page,
                            @Min(1) @Max(20) Integer pageSize, ReferenceAnalysisStatus status,
                            @Pattern(regexp = McpReadToolSupport.UUID_PATTERN) String categoryId, Sort sort, ProjectHistoryPlatform platform) { }
    public record GetInput(@NotNull @Pattern(regexp = McpReadToolSupport.UUID_PATTERN) String analysisId,
                           @Size(max = 4) List<@NotNull Section> sections,
                           @Size(min = 1, max = 7) List<@NotNull SourceMetadataSection> sourceMetadataSections) {
        public GetInput(String analysisId, List<Section> sections) {
            this(analysisId, sections, null);
        }
    }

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
        var data = support.publicMetadata(response);
        // DTO에는 전체 snapshot이 있다. 선택/크기 제한을 거치기 전에 자동 복사되지 않게 분리한다.
        Object snapshot = data.remove("sourceMetadata");
        var metadata = snapshot instanceof Map<?, ?> map ? map : null;
        var metadataSections = input.sourceMetadataSections() == null ? List.of("metrics")
                : McpReadToolSupport.sections(input.sourceMetadataSections(), SourceMetadataSection.values());
        return support.detail(data, result, selected,
                Arrays.stream(Section.values()).map(Enum::name).toList(),
                "누락된 분석은 같은 analysisId와 sections=[section], 원본 metadata는 sourceMetadataSections=[section]로 선택하세요. 다른 분석 section을 줄여 재시도하고 단일 항목도 제한을 넘으면 부캐 웹 상세에서 확인하세요.",
                metadataProvenance(metadata), metadataGroups(metadata), metadataSections);
    }

    private Map<String, Object> metadataProvenance(Map<?, ?> metadata) {
        var provenance = new LinkedHashMap<String, Object>();
        if (metadata != null) for (String field : List.of("schemaVersion", "collectedAt", "publishedAt")) {
            if (metadata.get(field) != null) provenance.put(field, metadata.get(field));
        }
        return provenance;
    }

    private Map<String, Map<String, Object>> metadataGroups(Map<?, ?> metadata) {
        var groups = new LinkedHashMap<String, Map<String, Object>>();
        if (metadata == null) return groups;
        // 공개 typed DTO 변환 결과만 사용한다. 정규화/개인정보 검증은 공용 DTO 경계가 담당한다.
        for (var section : SourceMetadataSection.values()) {
            String name = section.name();
            var fields = new LinkedHashMap<String, Object>();
            var keys = section == SourceMetadataSection.metrics
                    ? List.of("viewCount", "likeCount", "commentCount", "shareCount", "saveCount", "viewCountSource")
                    : List.of(name);
            for (String key : keys) if (metadata.get(key) != null) fields.put(key, metadata.get(key));
            if (metadata.get("truncatedFields") instanceof List<?> truncated) {
                var selectedTruncated = truncated.stream().filter(field -> field instanceof String text
                        && (text.equals(name) || text.startsWith(name + ".") || text.startsWith(name + "["))).toList();
                if (!selectedTruncated.isEmpty()) fields.put("truncatedFields", selectedTruncated);
            }
            if (!fields.isEmpty()) groups.put(name, fields);
        }
        return groups;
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
