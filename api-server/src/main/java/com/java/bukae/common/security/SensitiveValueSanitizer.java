package com.java.bukae.common.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.util.StringUtils;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Slack 등 외부 채널로 나가는 요청 단서를 보수적으로 정리한다.
 */
public final class SensitiveValueSanitizer {

    private static final String MASK = "***";
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final Set<String> SENSITIVE_KEYS = Set.of(
            "password",
            "passwd",
            "pwd",
            "token",
            "accesstoken",
            "refreshtoken",
            "authorization",
            "secret",
            "clientsecret",
            "apikey",
            "servicerolekey",
            "supabasekey",
            "billingkey",
            "authkey",
            "customerkey",
            "paymentkey",
            "cookie",
            "setcookie");

    private SensitiveValueSanitizer() {
    }

    public static String sanitizeRequestTarget(String requestUri, String rawQueryString) {
        if (!StringUtils.hasText(rawQueryString)) {
            return requestUri;
        }
        return requestUri + "?" + sanitizeQueryString(rawQueryString);
    }

    public static String sanitizeRequestPayload(String rawPayload, int snippetLimit) {
        if (!StringUtils.hasText(rawPayload)) {
            return "(empty)";
        }
        JsonNode parsedPayload = tryParseJson(rawPayload);
        if (parsedPayload == null || parsedPayload.isValueNode()) {
            return "(non-json payload omitted)";
        }

        JsonNode sanitizedPayload = parsedPayload.deepCopy();
        sanitizeNodeInPlace(sanitizedPayload);
        try {
            return truncate(OBJECT_MAPPER.writeValueAsString(sanitizedPayload), snippetLimit);
        } catch (Exception ignored) {
            return "(sanitized payload unavailable)";
        }
    }

    static String sanitizeQueryString(String rawQueryString) {
        if (!StringUtils.hasText(rawQueryString)) {
            return "";
        }

        String[] segments = rawQueryString.split("&", -1);
        StringBuilder sanitized = new StringBuilder(rawQueryString.length());
        for (int i = 0; i < segments.length; i++) {
            if (i > 0) {
                sanitized.append('&');
            }

            String segment = segments[i];
            int separatorIndex = segment.indexOf('=');
            String rawKey = separatorIndex >= 0 ? segment.substring(0, separatorIndex) : segment;
            if (!isSensitiveKey(rawKey)) {
                sanitized.append(segment);
                continue;
            }

            sanitized.append(rawKey).append('=').append(MASK);
        }
        return sanitized.toString();
    }

    private static JsonNode tryParseJson(String rawPayload) {
        try {
            return OBJECT_MAPPER.readTree(rawPayload);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static void sanitizeNodeInPlace(JsonNode node) {
        if (node instanceof ObjectNode objectNode) {
            List<String> fieldNames = new ArrayList<>();
            objectNode.fieldNames().forEachRemaining(fieldNames::add);
            for (String fieldName : fieldNames) {
                if (isSensitiveKey(fieldName)) {
                    objectNode.put(fieldName, MASK);
                    continue;
                }
                sanitizeNodeInPlace(objectNode.get(fieldName));
            }
            return;
        }

        if (node instanceof ArrayNode arrayNode) {
            for (JsonNode child : arrayNode) {
                sanitizeNodeInPlace(child);
            }
        }
    }

    private static boolean isSensitiveKey(String rawKey) {
        return SENSITIVE_KEYS.contains(normalizeKey(rawKey));
    }

    private static String normalizeKey(String rawKey) {
        if (!StringUtils.hasText(rawKey)) {
            return "";
        }
        String decodedKey = URLDecoder.decode(rawKey, StandardCharsets.UTF_8);
        return decodedKey
                .replaceAll("[^A-Za-z0-9]", "")
                .toLowerCase(Locale.ROOT);
    }

    private static String truncate(String value, int snippetLimit) {
        if (snippetLimit <= 0 || value.length() <= snippetLimit) {
            return value;
        }
        return value.substring(0, snippetLimit) + "...(truncated)";
    }
}
