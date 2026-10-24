package com.java.bukae.project.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.victools.jsonschema.generator.SchemaGenerator;
import com.java.bukae.project.entity.CommonReferenceAnalysisStatus;
import com.java.bukae.project.ideation.ReferenceIdeationService;
import io.modelcontextprotocol.server.McpStatelessServerFeatures.SyncToolSpecification;
import jakarta.validation.Validator;
import jakarta.validation.constraints.*;

import java.util.*;

/** 인사이트 내부 bundle이나 artifact를 읽지 않는 공개 조회 어댑터. */
public final class ReferenceIdeationTools {
    private final ReferenceIdeationService service;
    private final McpReadToolSupport support;

    public ReferenceIdeationTools(ReferenceIdeationService service, ObjectMapper mapper,
                                  SchemaGenerator generator, Validator validator, McpReadLimits limits) {
        this.service = service;
        this.support = new McpReadToolSupport(mapper, generator, validator, limits);
    }

    public List<SyncToolSpecification> specifications() {
        return List.of(support.specification("list_reference_ideations",
                        "본인 인사이트 공개 metadata 목록. offset 기본 0, limit 기본 20(1~20). 본문은 get_reference_ideation으로 조회합니다.",
                        ListInput.class, this::list),
                support.specification("get_reference_ideation",
                        "본인 인사이트 공개 상태/실패/ideas. sections 생략 시 ideas. 프롬프트/PDF는 제공하지 않습니다. 크기 초과 시 부캐 웹에서 확인합니다.",
                        GetInput.class, this::get));
    }

    public enum Section { ideas }
    public record ListInput(@Min(0) @Max(Integer.MAX_VALUE - 21) Integer offset,
                            @Min(1) @Max(20) Integer limit) { }
    public record GetInput(@NotNull @Pattern(regexp = McpReadToolSupport.UUID_PATTERN) String ideationId,
                           @Size(min = 1, max = 1) List<@NotNull Section> sections) { }

    private Map<String, Object> list(UUID owner, ListInput input) {
        int offset = input.offset() == null ? 0 : input.offset();
        int limit = input.limit() == null ? 20 : input.limit();
        var response = service.listOwned(owner, limit, offset);
        var data = new LinkedHashMap<String, Object>();
        data.put("schemaVersion", response.schemaVersion());
        data.put("items", response.items().stream().map(support::publicMetadata).toList());
        data.put("limit", response.limit());
        data.put("offset", response.offset());
        data.put("hasMore", response.hasMore());
        data.put("nextOffset", response.hasMore() ? offset + limit : null);
        return support.list(data, true, List.of("ideas"),
                "목록은 metadata만 포함합니다. 본문은 get_reference_ideation(ideationId=referenceIdeationId). 다음 목록은 offset=nextOffset.");
    }

    private Map<String, Object> get(UUID owner, GetInput input) {
        var selected = McpReadToolSupport.sections(input.sections(), Section.values());
        var response = service.getOwned(owner, UUID.fromString(input.ideationId()));
        var result = response.status() == CommonReferenceAnalysisStatus.COMPLETED ? publicResult(response.result()) : null;
        return support.detail(support.publicMetadata(response), result, selected, List.of("ideas"),
                "get_reference_ideation에서 같은 ideationId와 sections=[ideas]로 조회합니다. 단일 section도 제한을 넘으면 부캐 웹 상세에서 확인하세요.");
    }

    private Map<String, Object> publicResult(Map<String, Object> raw) {
        if (raw == null || !"reference-ideation.v1".equals(raw.get("schemaVersion"))) {
            throw new McpReadToolSupport.PublicResultUnavailable();
        }
        // 내부 AI bundle과 공개 결과는 별개다. 알려진 공개 ideas 필드만 전송한다.
        return Map.of("schemaVersion", raw.get("schemaVersion"), "ideas", support.objects(raw.get("ideas"), value -> {
            var base = support.object(value, "type,title,direction,derivationSummary", "", "");
            var idea = (Map<?, ?>) value;
            switch ((String) base.get("type")) {
                case "TOPIC_STYLE_TRANSFER" -> base.putAll(support.object(value,
                        "topicSourceId,styleSourceId,explanation,productionExample,hookExample", "", ""));
                case "FRAMEWORK_APPLICATION" -> {
                    base.putAll(support.object(value, "frameworkExplanation,expansionExplanation,expansionExample", "", ""));
                    base.put("sourceApplications", support.object(idea.get("sourceApplications"), "a,b", "", ""));
                    base.put("contentExample", support.object(idea.get("contentExample"), "title,developmentExplanation", "", ""));
                }
                case "FORMAT_CREATION" -> base.putAll(support.object(value,
                        "sourcePrincipleExplanation,newFormatExplanation,sharedDevelopmentExplanation,hookExample", "", "applicationExamples"));
                default -> throw new McpReadToolSupport.PublicResultUnavailable();
            }
            return base;
        }));
    }
}
