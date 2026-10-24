package com.java.bukae.project.mcp;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.github.victools.jsonschema.generator.SchemaGenerator;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.security.mcp.McpRequestPrincipal;
import io.modelcontextprotocol.server.McpStatelessServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.spec.McpSchema;
import jakarta.validation.Validator;

import java.util.*;
import java.util.function.BiFunction;

/** MCP 전송에만 적용하는 strict 입력, 공개 오류와 응답 크기 경계. */
final class McpReadToolSupport {
    static final String UUID_PATTERN = "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$";
    static final int STRUCTURED_LIMIT = 24 * 1024;
    static final int RESULT_LIMIT = 64 * 1024;
    private static final TypeReference<LinkedHashMap<String, Object>> MAP = new TypeReference<>() {};
    private final ObjectMapper mapper;
    private final ObjectMapper strictMapper;
    private final SchemaGenerator generator;
    private final Validator validator;
    private final McpReadLimits limits;

    McpReadToolSupport(ObjectMapper mapper, SchemaGenerator generator, Validator validator, McpReadLimits limits) {
        this.mapper = mapper;
        this.strictMapper = mapper.copy().disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
                .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
                .enable(DeserializationFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        this.generator = generator;
        this.validator = validator;
        this.limits = limits;
    }

    <T> SyncToolSpecification specification(String name, String description, Class<T> input,
                                            BiFunction<UUID, T, Map<String, Object>> handler) {
        ObjectNode schema = generator.generateSchema(input);
        schema.put("additionalProperties", false);
        rejectAdvertisedNulls(schema);
        if (schema.path("properties").path("sections") instanceof ObjectNode sections) sections.put("uniqueItems", true);
        return SyncToolSpecification.builder().tool(McpSchema.Tool.builder(name, mapper.convertValue(schema, MAP))
                .description(description)
                .annotations(McpSchema.ToolAnnotations.builder().readOnlyHint(true)
                        .destructiveHint(false).idempotentHint(true).openWorldHint(false).build()).build())
                .callHandler((context, request) -> {
                    try {
                        if (!(context.get(McpRequestPrincipal.ATTRIBUTE) instanceof McpRequestPrincipal principal)) {
                            throw new BusinessException(ErrorCode.LOGIN_REQUIRED);
                        }
                        if (!principal.scopes().contains("reference:read")) throw new BusinessException(ErrorCode.ACCESS_DENIED);
                        // MCP의 arguments는 optional이다. 생략은 기본 조회 입력이며,
                        // 명시한 필드의 null은 아래 strict 검증에서 계속 거부한다.
                        JsonNode raw = mapper.valueToTree(request.arguments() == null ? Map.of() : request.arguments());
                        T parsed;
                        try {
                            if (raw == null || !raw.isObject() || containsNull(raw)) throw new IllegalArgumentException();
                            parsed = strictMapper.treeToValue(raw, input);
                            if (!validator.validate(parsed).isEmpty()) throw new IllegalArgumentException();
                            if (raw.path("sections").isArray()) {
                                var seen = new HashSet<JsonNode>();
                                for (JsonNode section : raw.path("sections")) {
                                    if (!seen.add(section)) throw new IllegalArgumentException();
                                }
                            }
                        } catch (Exception invalidInput) {
                            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
                        }
                        return result(limits.execute(principal.userId(), () -> handler.apply(principal.userId(), parsed)), false);
                    } catch (McpReadLimits.Rejected rejected) {
                        return result(Map.of("code", rejected.code(), "message", "조회가 일시 제한되었습니다. 잠시 후 다시 시도해 주세요.",
                                "retryable", true), true);
                    } catch (BusinessException failure) {
                        return error(failure.getErrorCode().getCode(), failure.getErrorCode().getMessage());
                    } catch (PublicResultUnavailable unavailable) {
                        return error("RESULT_UNAVAILABLE", "공개 결과 형식을 사용할 수 없습니다. 부캐 웹에서 확인해 주세요.");
                    } catch (ResponseTooLarge oversized) {
                        return error("RESPONSE_TOO_LARGE", "응답 크기 제한을 초과했습니다. pageSize/limit을 줄이거나 sections를 선택하고, 단일 항목은 부캐 웹에서 확인해 주세요.");
                    } catch (Exception unexpected) {
                        // 예외 상세에는 SQL/provider 응답 등이 포함될 수 있으므로 외부에 전달하지 않는다.
                        return error("INTERNAL", "조회 요청을 처리하지 못했습니다.");
                    }
                }).build();
    }

    private void rejectAdvertisedNulls(JsonNode node) {
        // 전역 생성기는 기존 HTTP DTO의 nullable 의미를 보존한다. 이 MCP 입력에만
        // optional=생략 가능, present=null 거부라는 runtime 계약을 적용한다.
        if (node instanceof ObjectNode object) {
            if (object.path("type").isArray()) {
                var types = mapper.createArrayNode();
                object.path("type").forEach(type -> { if (!"null".equals(type.asText())) types.add(type); });
                object.set("type", types);
            }
            for (String key : List.of("anyOf", "oneOf", "enum")) {
                if (object.path(key).isArray()) {
                    var choices = mapper.createArrayNode();
                    object.path(key).forEach(choice -> {
                        if (!choice.isNull() && !"null".equals(choice.path("type").asText())) choices.add(choice);
                    });
                    object.set(key, choices);
                }
            }
        }
        if (node.isContainerNode()) node.forEach(this::rejectAdvertisedNulls);
    }

    private boolean containsNull(JsonNode value) {
        if (value.isNull()) return true;
        if (value.isContainerNode()) for (JsonNode child : value) if (containsNull(child)) return true;
        return false;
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
        var omitted = new ArrayList<>(all);
        omitted.removeAll(selected);
        var truncated = new ArrayList<String>();
        var result = available == null ? null : new LinkedHashMap<String, Object>();
        if (result != null) result.put("schemaVersion", available.get("schemaVersion"));
        data.put("result", result);
        // 결과는 section 단위로만 제한한다. 문자열/JSON을 잘라 완전한 결과처럼 보이게 하지 않는다.
        if (result != null) for (String section : selected) {
            result.put(section, available.get(section));
            if (!fits(envelope(data, !omitted.isEmpty(), omitted, truncated, next))) {
                result.remove(section);
                omitted.add(section);
                truncated.add("result." + section);
            }
        }
        var envelope = envelope(data, !omitted.isEmpty(), omitted, truncated, next);
        if (!fits(envelope)) throw new ResponseTooLarge();
        return envelope;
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
        try {
            return McpSchema.CallToolResult.builder().structuredContent(body)
                    .addTextContent(mapper.writeValueAsString(body)).isError(error).build();
        } catch (Exception invalidResult) { throw new PublicResultUnavailable(); }
    }

    private McpSchema.CallToolResult error(String code, String message) {
        return result(Map.of("code", code, "message", message, "retryable", false), true);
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
