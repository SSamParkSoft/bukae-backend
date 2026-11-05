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
import java.util.function.Function;

/** 읽기/생성의 전송 계약만 공유한다. 조회 제한·projection·접수 정책은 각 어댑터에 남긴다. */
final class McpToolSupport {
    static final String UUID_PATTERN = "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$";
    private static final String PRICING_URL = "https://bukae.co.kr/pricing";
    private static final TypeReference<LinkedHashMap<String, Object>> MAP = new TypeReference<>() {};
    private final ObjectMapper mapper;
    private final ObjectMapper strictMapper;
    private final SchemaGenerator generator;
    private final Validator validator;

    McpToolSupport(ObjectMapper mapper, SchemaGenerator generator, Validator validator) {
        this.mapper = mapper;
        this.strictMapper = mapper.copy().disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
                .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
                .enable(DeserializationFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        this.generator = generator;
        this.validator = validator;
    }

    <T> SyncToolSpecification specification(String name, String description, Class<T> input, String scope,
            McpSchema.ToolAnnotations annotations, BiFunction<McpRequestPrincipal, T, Map<String, Object>> handler,
            Function<Exception, Map<String, Object>> failureBody) {
        ObjectNode schema = generator.generateSchema(input);
        strictSchema(schema);
        return SyncToolSpecification.builder().tool(McpSchema.Tool.builder(name, mapper.convertValue(schema, MAP))
                .description(description).annotations(annotations).build()).callHandler((context, request) -> {
            try {
                if (!(context.get(McpRequestPrincipal.ATTRIBUTE) instanceof McpRequestPrincipal principal)) {
                    throw new BusinessException(ErrorCode.LOGIN_REQUIRED);
                }
                if (!principal.scopes().contains(scope)) throw new BusinessException(ErrorCode.ACCESS_DENIED);
                T parsed;
                try {
                    // arguments 생략은 빈 입력이다. 명시 null은 중첩 DTO/배열까지 거부한다.
                    JsonNode raw = mapper.valueToTree(request.arguments() == null ? Map.of() : request.arguments());
                    if (raw == null || !raw.isObject()) throw new IllegalArgumentException();
                    validateTree(raw, schema, schema);
                    parsed = strictMapper.treeToValue(raw, input);
                    if (!validator.validate(parsed).isEmpty()) throw new IllegalArgumentException();
                } catch (Exception invalid) { throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE); }
                return result(handler.apply(principal, parsed), false);
            } catch (BusinessException failure) {
                return result(error(failure.getErrorCode()), true);
            } catch (Exception failure) {
                // 분류기는 고정 공개 문구만 반환한다. SQL/provider 예외 상세는 전송하지 않는다.
                return result(failureBody.apply(failure), true);
            }
        }).build();
    }

    private void strictSchema(JsonNode node) {
        if (node instanceof ObjectNode object) {
            if (object.has("properties") || "object".equals(object.path("type").asText())) {
                object.put("additionalProperties", false);
            }
            // UUID.fromString은 축약 표기도 받으므로 schema/runtime 모두 canonical 형태를 강제한다.
            if ("uuid".equals(object.path("format").asText())) object.put("pattern", UUID_PATTERN);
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
            for (String field : List.of("sections", "sourceMetadataSections")) {
                if (object.path("properties").path(field) instanceof ObjectNode sections) sections.put("uniqueItems", true);
            }
        }
        if (node.isContainerNode()) node.forEach(this::strictSchema);
    }

    private void validateTree(JsonNode value, JsonNode schema, JsonNode root) {
        if (value.isNull()) throw new IllegalArgumentException();
        if (schema.has("$ref")) {
            String ref = schema.path("$ref").asText();
            if (ref.startsWith("#/")) schema = root.at(ref.substring(1));
        }
        // Jackson의 String 역직렬화는 ALLOW_COERCION_OF_SCALARS=false여도 숫자를 받을 수 있다.
        // 중첩 입력도 광고된 JSON 타입을 먼저 검사하여 mapper별 coercion 차이를 차단한다.
        JsonNode types = schema.path("type");
        if (types.isTextual() && !matchesType(value, types.asText())) throw new IllegalArgumentException();
        if (types.isArray()) {
            boolean matches = false;
            for (var type : types) if (matchesType(value, type.asText())) matches = true;
            if (!matches) throw new IllegalArgumentException();
        }
        if (value.isTextual() && "uuid".equals(schema.path("format").asText())
                && !value.asText().matches(UUID_PATTERN)) throw new IllegalArgumentException();
        if (value.isObject()) {
            var fields = value.fields();
            while (fields.hasNext()) {
                var field = fields.next();
                if (!schema.path("properties").has(field.getKey())) throw new IllegalArgumentException();
                validateTree(field.getValue(), schema.path("properties").path(field.getKey()), root);
            }
        } else if (value.isArray()) {
            var seen = new HashSet<JsonNode>();
            for (var item : value) {
                if (schema.path("uniqueItems").asBoolean() && !seen.add(item)) throw new IllegalArgumentException();
                validateTree(item, schema.path("items"), root);
            }
        }
    }

    private boolean matchesType(JsonNode value, String type) {
        return switch (type) {
            case "string" -> value.isTextual();
            case "integer" -> value.isIntegralNumber();
            case "number" -> value.isNumber();
            case "boolean" -> value.isBoolean();
            case "object" -> value.isObject();
            case "array" -> value.isArray();
            default -> false;
        };
    }

    McpSchema.CallToolResult result(Map<String, Object> body, boolean error) {
        try {
            return McpSchema.CallToolResult.builder().structuredContent(body)
                    .addTextContent(mapper.writeValueAsString(body)).isError(error).build();
        } catch (Exception invalid) { throw new IllegalStateException("Cannot serialize public MCP result", invalid); }
    }

    private static Map<String, Object> error(ErrorCode code) {
        if (code == ErrorCode.BETA_TRIAL_EXHAUSTED) {
            // 진행 중 예약도 한도에 포함하므로 원문을 보존한다. action을 읽지 않는 클라이언트에도 URL을 전달한다.
            return Map.of("code", code.getCode(),
                    "message", code.getMessage() + " 계속 이용하려면 요금제 확인: " + PRICING_URL,
                    "retryable", false,
                    "action", Map.of("label", "요금제 확인", "url", PRICING_URL));
        }
        return error(code.getCode(), code.getMessage());
    }

    static Map<String, Object> error(String code, String message) {
        return Map.of("code", code, "message", message, "retryable", false);
    }
}
