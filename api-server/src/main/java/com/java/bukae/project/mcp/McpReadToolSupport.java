package com.java.bukae.project.mcp;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.*;
import com.github.victools.jsonschema.generator.SchemaGenerator;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.security.mcp.McpScopePolicy;
import io.modelcontextprotocol.server.McpStatelessServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.spec.McpSchema;
import jakarta.validation.Validator;

import java.util.*;
import java.util.function.BiFunction;

/** MCP 전송에만 적용하는 strict 입력, 공개 오류와 응답 크기 경계. */
final class McpReadToolSupport {
    static final String UUID_PATTERN = McpToolSupport.UUID_PATTERN;
    static final int STRUCTURED_LIMIT = 24 * 1024;
    static final int RESULT_LIMIT = 64 * 1024;
    private static final TypeReference<LinkedHashMap<String, Object>> MAP = new TypeReference<>() {};
    private final ObjectMapper mapper;
    private final McpToolSupport common;
    private final McpReadLimits limits;

    McpReadToolSupport(ObjectMapper mapper, SchemaGenerator generator, Validator validator, McpReadLimits limits) {
        this.mapper = mapper;
        this.common = new McpToolSupport(mapper, generator, validator);
        this.limits = limits;
    }

    <T> SyncToolSpecification specification(String name, String description, Class<T> input,
                                            BiFunction<UUID, T, Map<String, Object>> handler) {
        return common.specification(name, description, input, McpScopePolicy.READ,
                McpSchema.ToolAnnotations.builder().readOnlyHint(true).destructiveHint(false)
                        .idempotentHint(true).openWorldHint(false).build(),
                (principal, parsed) -> limits.execute(principal.userId(), () -> handler.apply(principal.userId(), parsed)),
                failure -> {
                    if (failure instanceof McpReadLimits.Rejected rejected) {
                        return Map.of("code", rejected.code(), "message", "조회가 일시 제한되었습니다. 잠시 후 다시 시도해 주세요.", "retryable", true);
                    }
                    if (failure instanceof PublicResultUnavailable) return McpToolSupport.error("RESULT_UNAVAILABLE", "공개 결과 형식을 사용할 수 없습니다. 부캐 웹에서 확인해 주세요.");
                    if (failure instanceof ResponseTooLarge) return McpToolSupport.error("RESPONSE_TOO_LARGE", "응답 크기 제한을 초과했습니다. pageSize/limit을 줄이거나 sections를 선택하고, 단일 항목은 부캐 웹에서 확인해 주세요.");
                    return McpToolSupport.error("INTERNAL", "조회 요청을 처리하지 못했습니다.");
                });
    }

    LinkedHashMap<String, Object> publicMetadata(Object dto) {
        var data = mapper.convertValue(dto, MAP);
        data.remove("result");
        return data;
    }

    Map<String, Object> list(Object data, boolean partial, List<String> omitted, String next) {
        var envelope = envelope(data, partial, omitted, List.of(), next);
        if (!fits(envelope)) throw new ResponseTooLarge();
        return envelope;
    }

    Map<String, Object> detail(Map<String, Object> data, Map<String, Object> available,
                               List<String> selected, List<String> all, String next) {
        return detail(data, available, selected, all, next, Map.of(), Map.of(), List.of());
    }

    Map<String, Object> detail(Map<String, Object> data, Map<String, Object> available,
                               List<String> selected, List<String> all, String next,
                               Map<String, Object> provenance, Map<String, Map<String, Object>> metadataGroups,
                               List<String> metadataSections) {
        var omitted = new ArrayList<>(all);
        omitted.removeAll(selected);
        var truncated = new ArrayList<String>();
        var result = available == null ? null : new LinkedHashMap<String, Object>();
        if (result != null) result.put("schemaVersion", available.get("schemaVersion"));
        data.put("result", result);
        var snapshot = new LinkedHashMap<>(provenance);
        if (!provenance.isEmpty()) data.put("sourceMetadata", snapshot);
        // 뒤에 붙는 metadata 누락 표시까지 예약해야 경계 근처 분석 결과도 최종 envelope를 넘지 않는다.
        var metadataPaths = metadataGroups.keySet().stream().map(name -> "sourceMetadata." + name).toList();
        // 결과는 section 단위로만 제한한다. 문자열/JSON을 잘라 완전한 결과처럼 보이게 하지 않는다.
        if (result != null) for (String section : selected) {
            result.put(section, available.get(section));
            if (!fitsDetail(data, omitted, truncated, next, metadataPaths)) {
                result.remove(section);
                omitted.add(section);
                truncated.add("result." + section);
            }
        }
        // 분석 section을 먼저 확보한다. 큰 caption/comments가 기존 선택 결과를 밀어내지 않는다.
        for (var entry : metadataGroups.entrySet()) {
            String path = "sourceMetadata." + entry.getKey();
            if (!metadataSections.contains(entry.getKey())) {
                omitted.add(path);
                continue;
            }
            var previous = new LinkedHashMap<>(snapshot);
            var fields = entry.getValue();
            snapshot.putAll(fields);
            if (previous.get("truncatedFields") instanceof List<?> prior
                    && fields.get("truncatedFields") instanceof List<?> added) {
                var merged = new ArrayList<Object>(prior);
                merged.addAll(added);
                snapshot.put("truncatedFields", merged);
            }
            if (!fitsDetail(data, omitted, truncated, next, metadataPaths)) {
                snapshot.clear();
                snapshot.putAll(previous);
                omitted.add(path);
                truncated.add(path);
            }
        }
        var envelope = envelope(data, !omitted.isEmpty(), omitted, truncated, next);
        if (!fits(envelope)) throw new ResponseTooLarge();
        return envelope;
    }

    private boolean fitsDetail(Map<String, Object> data, List<String> omitted, List<String> truncated,
                               String next, List<String> metadataPaths) {
        var reservedOmitted = new LinkedHashSet<>(omitted);
        reservedOmitted.addAll(metadataPaths);
        var reservedTruncated = new LinkedHashSet<>(truncated);
        reservedTruncated.addAll(metadataPaths);
        return fits(envelope(data, !reservedOmitted.isEmpty(), List.copyOf(reservedOmitted),
                List.copyOf(reservedTruncated), next));
    }

    private Map<String, Object> envelope(Object data, boolean partial, List<String> omitted,
                                         List<String> truncated, String next) {
        var envelope = new LinkedHashMap<String, Object>();
        envelope.put("data", data);
        envelope.put("partial", partial);
        envelope.put("omittedSections", List.copyOf(omitted));
        envelope.put("truncatedPaths", List.copyOf(truncated));
        envelope.put("nextRetrieval", next);
        return envelope;
    }

    private boolean fits(Map<String, Object> value) {
        try {
            // TextContent는 JSON을 한 번 더 escape하므로 실제 CallToolResult의 크기도 별도로 측정한다.
            return mapper.writeValueAsBytes(value).length <= STRUCTURED_LIMIT
                    && mapper.writeValueAsBytes(result(value, false)).length <= RESULT_LIMIT;
        } catch (Exception invalidResult) { throw new PublicResultUnavailable(); }
    }

    private McpSchema.CallToolResult result(Map<String, Object> body, boolean error) {
        return common.result(body, error);
    }

    static <E extends Enum<E>> List<String> sections(List<E> selected, E[] all) {
        if (selected == null) return Arrays.stream(all).map(Enum::name).toList();
        if (new HashSet<>(selected).size() != selected.size()) throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        return selected.stream().map(Enum::name).toList();
    }

    /** 공개 DTO의 동적 Map에서도 정해진 공개 필드만 고른다. 알 수 없는 키는 전달하지 않는다. */
    Map<String, Object> object(Object value, String textFields, String numberFields, String textListFields) {
        if (!(value instanceof Map<?, ?> source)) throw new PublicResultUnavailable();
        var output = new LinkedHashMap<String, Object>();
        for (String key : fields(textFields)) {
            Object text = source.get(key);
            if (!(text instanceof String) && !(text instanceof UUID && key.endsWith("Id"))) throw new PublicResultUnavailable();
            output.put(key, text);
        }
        for (String key : fields(numberFields)) {
            if (!(source.get(key) instanceof Number number)) throw new PublicResultUnavailable();
            output.put(key, number);
        }
        for (String key : fields(textListFields)) {
            if (!(source.get(key) instanceof List<?> values) || values.stream().anyMatch(item -> !(item instanceof String))) {
                throw new PublicResultUnavailable();
            }
            output.put(key, values);
        }
        return output;
    }

    private List<String> fields(String fields) { return fields.isEmpty() ? List.of() : List.of(fields.split(",")); }

    List<Map<String, Object>> objects(Object value, java.util.function.Function<Object, Map<String, Object>> projection) {
        if (!(value instanceof List<?> list)) throw new PublicResultUnavailable();
        return list.stream().map(projection).toList();
    }

    static final class PublicResultUnavailable extends RuntimeException { }
    private static final class ResponseTooLarge extends RuntimeException { }
}
